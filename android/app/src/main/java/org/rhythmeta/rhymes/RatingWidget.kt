package org.rhythmeta.rhymes

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.widget.RemoteViews
import androidx.compose.runtime.*
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.rhythmeta.rhymes.core.font.AppFontRepository
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.components.format
import org.rhythmeta.rhymes.ui.profile.automaticVersion
import org.rhythmeta.rhymes.ui.theme.ThemePreferences

internal data class WidgetImage(val bitmap: Bitmap, val description: String)

internal suspend fun Context.widgetImage(profile: Profile?, best: Best?): WidgetImage {
    val fonts = ThemePreferences(this).load().fonts
    val faces = AppFontRepository(this).resolveTypefaces(fonts, resources.configuration.locales[0], listOf(400, 700))
    val regular = faces[400] ?: Typeface.DEFAULT
    val bold = faces[700] ?: Typeface.DEFAULT_BOLD
    val avatar = profile?.avatarFile?.let { AvatarFiles(this).read(it) }
    val side = (148 * resources.displayMetrics.density).toInt().coerceIn(148, 640)
    val bitmap = createBitmap(side, side)
    val canvas = Canvas(bitmap)
    canvas.scale(side / 148f, side / 148f)
    val primary = getColor(R.color.widget_primary)
    val secondary = getColor(R.color.widget_secondary)
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val description = mutableListOf<String>()

    fun label(text: String, x: Float, baseline: Float, size: Float, strong: Boolean = false) {
        description.add(text)
        paint.typeface = if (strong) bold else regular
        paint.textSize = size
        paint.color = if (strong) primary else secondary
        val line = text.replace('\n', ' ').replace('\r', ' ')
        val visible = TextUtils.ellipsize(line, paint, 136f - x, TextUtils.TruncateAt.END)
        canvas.drawText(visible.toString(), x, baseline, paint)
    }

    if (profile != null) {
        if (avatar != null) {
            val dx = (avatar.width - avatar.height).coerceAtLeast(0) / 2
            val dy = (avatar.height - avatar.width).coerceAtLeast(0) / 2
            canvas.save()
            canvas.clipPath(Path().apply { addCircle(31f, 31f, 19f, Path.Direction.CW) })
            canvas.drawBitmap(
                avatar, Rect(dx, dy, avatar.width - dx, avatar.height - dy),
                RectF(12f, 12f, 50f, 50f), paint,
            )
            canvas.restore()
        }
        val start = if (avatar == null) 12f else 58f
        label(profile.name, start, 29f, 16f, true)
        label(profile.server.displayName, start, 45f, 11f)
    }

    val rating = best?.takeIf { it.old.isNotEmpty() || it.recent.isNotEmpty() }?.rating
    if (rating != null && profile != null) {
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val gradient = when (profile.game) {
            Game.MAIMAI -> RatingBadgeColors.maimai(rating.toInt(), dimOnLightSurface = !dark)
            Game.ONGEKI -> RatingBadgeColors.ongeki(rating, darkTheme = dark)
            Game.CHUNITHM -> RatingBadgeColors.chunithm(rating, darkTheme = dark)
        }
        paint.typeface = bold
        paint.textSize = 28f
        val digits = profile.game.format(rating)
        val width = paint.measureText(digits)
        if (width > 124f) paint.textSize *= 124f / width
        paint.shader = LinearGradient(
            12f, 92f, if (!gradient.vertical) 12f + paint.measureText(digits) else 12f, 114f,
            gradient.colors.toIntArray(), null, Shader.TileMode.CLAMP,
        )
        canvas.drawText(digits, 12f, 114f, paint)
        paint.shader = null
        description.add(digits)
        label(if (profile.game == Game.MAIMAI) "DX Rating" else "Rating", 12f, 133f, 11f)
    } else {
        val message = when {
            profile == null -> appString(R.string.text_create_a_profile_first)
            best == null -> appString(R.string.text_waiting_for_song_data)
            else -> appString(R.string.best50_export_no_scores)
        }
        label(message, 12f, 128f, 11f)
    }
    return WidgetImage(bitmap, description.joinToString(", "))
}

private fun Context.remoteViews(image: WidgetImage): RemoteViews {
    val click = PendingIntent.getActivity(
        this, 0, widgetLaunchIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return RemoteViews(packageName, R.layout.widget_rating).apply {
        setOnClickPendingIntent(R.id.widget_root, click)
        setViewVisibility(R.id.widget_loading, View.GONE)
        setImageViewBitmap(R.id.widget_content, image.bitmap)
        setContentDescription(R.id.widget_content, image.description)
    }
}

internal fun Context.widgetLaunchIntent(): Intent =
    Intent.makeMainActivity(ComponentName(this, MainActivity::class.java))
        .setPackage(packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

internal class RatingWidgets(private val app: RhymesApplication) {
    private val prefs = app.getSharedPreferences("rating_widget", Context.MODE_PRIVATE)
    private val lock = Mutex()
    var fixedId by mutableStateOf(prefs.getString("profile", null))
        private set

    fun select(id: String?) {
        fixedId = id
        prefs.edit().putString("profile", id).apply()
    }

    fun player(library: Library): Profile? =
        library.profiles.firstOrNull { it.id == fixedId } ?: library.active

    // Launcher requests may arrive without an activity or a warm catalog.
    suspend fun refresh() = lock.withLock {
        val library = app.store.data.first()[libraryKey]?.let { Library.decode(it) } ?: Library()
        val profile = player(library)
        val best = profile?.let {
            val catalog = app.updates.status(it.game).first { state -> state.stage != UpdateStage.RESTORING }.installed
            library.resolvedFor(it, catalog).best(it, catalog, it.automaticVersion(catalog?.versions ?: VersionIndex.bundled))
        }
        publish(profile, best)
    }

    suspend fun sync(profile: Profile?, best: Best?) {
        if (fixedId != null && fixedId != profile?.id) select(null)
        if (profile != null && profile.game != Game.ONGEKI && best == null) {
            val status = app.updates.status(profile.game).first { it.stage != UpdateStage.RESTORING }
            if (status.installed != null || profile.game == Game.CHUNITHM) return
        }
        withContext(Dispatchers.IO) {
            lock.withLock { publish(profile, best) }
        }
    }

    private suspend fun publish(profile: Profile?, best: Best?) {
        val manager = AppWidgetManager.getInstance(app)
        val ids = manager.getAppWidgetIds(ComponentName(app, RatingWidgetProvider::class.java))
        if (ids.isEmpty()) return
        try {
            manager.updateAppWidget(ids, app.remoteViews(app.widgetImage(profile, best)))
        } catch (error: RuntimeException) {
            if (error is CancellationException) throw error
            android.util.Log.w("RatingWidget", "Unable to publish widget", error)
        }
    }
}

class RatingWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCALE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AppWidgetManager.ACTION_APPWIDGET_UPDATE,
            AppWidgetManager.ACTION_APPWIDGET_RESTORED,
            AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        withTimeoutOrNull(8500) {
                            (context.applicationContext as RhymesApplication).ratingWidgets.refresh()
                        }
                    } catch (error: Exception) {
                        android.util.Log.w("RatingWidget", "Unable to refresh widget", error)
                    } finally {
                        pending.finish()
                    }
                }
            }
            else -> super.onReceive(context, intent)
        }
    }
}

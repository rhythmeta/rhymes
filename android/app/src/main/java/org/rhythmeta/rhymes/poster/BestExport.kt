package org.rhythmeta.rhymes.poster

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.time.LocalDate
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun RowScope.BestExportMenu(
    profile: Profile, catalog: InstalledCatalog?, poster: BestPoster?, settings: BestSettings,
    expanded: Boolean, onExpandedChange: (Boolean) -> Unit, message: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = MochiTheme.colorScheme.isDark
    val mai = profile.game == Game.MAIMAI
    var busy by remember { mutableStateOf(false) }
    val items = persistentListOf(
        MochiItem(appString(R.string.text_save_to_album), icon = { Symbol("download", it) }),
        MochiItem(appString(R.string.text_share), icon = { Symbol("share", it) }),
    )
    MochiBarGroupDropdownItem(
        expanded, onExpandedChange, items, onItemClick = { index ->
            onExpandedChange(false)
            if (poster != null && !busy) {
                busy = true
                scope.launch {
                    var error = if (mai) appString(R.string.text_unable_to_export_image) else appString(R.string.text_cannot_create_image)
                    try {
                        val image = renderPoster(context, profile, catalog, poster, settings, dark)
                        ensureActive()
                        if (index == 0) {
                            error = appString(R.string.text_could_not_save)
                            try {
                                WebpImageExport.saveToGallery(context, image, "rhymes-best", "Empty Best image")
                                message(if (mai) appString(R.string.text_image_saved_to_album) else appString(R.string.text_saved_to_photos))
                            } finally {
                                image.delete()
                            }
                        } else {
                            context.startActivity(WebpImageExport.chooserIntent(context, image, appString(R.string.text_rhymes_best)))
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        message(error)
                    } catch (failure: OutOfMemoryError) {
                        message(error)
                    } finally {
                        busy = false
                    }
                }
            }
        },
        enabled = poster != null && !busy,
    ) {
        MorphSymbol(if (busy) "hourglass" else "share", label = when {
            busy -> if (mai) appString(R.string.text_exporting_image) else appString(R.string.text_creating_image)
            mai -> appString(R.string.text_export_image)
            else -> appString(R.string.text_share)
        })
    }
}

private suspend fun renderPoster(
    context: Context, profile: Profile, catalog: InstalledCatalog?, poster: BestPoster,
    settings: BestSettings, dark: Boolean,
): File = withContext(Dispatchers.Default) {
    val avatar = profile.avatarFile?.let { AvatarFiles(context).resolve(it) }
    val version = profile.copy(gameVersion = settings.version ?: profile.gameVersion)
        .versionLabel(catalog?.versions ?: VersionIndex.bundled)
    val server = profile.server.displayName
    when (profile.game) {
        Game.MAIMAI -> checkNotNull(Best50ImageExporter.renderToCache(
            context, poster, profile.name, version, dark, server, avatar, settings,
        ))
        Game.ONGEKI -> error("ONGEKI score export is unavailable")
        Game.CHUNITHM -> BestTableImageExporter.renderToCache(
            context, poster.old, poster.recent, poster.rating, settings.old, settings.recent,
            settings.filters, version, server,
            profile.name, avatar?.path, dark, LocalDate.now(),
        )
    }
}

// Keep one immutable URI per share. Both the gallery and Sharesheet use the original bytes.
internal suspend fun encodePoster(context: Context, bitmap: Bitmap, prefix: String = "rhymes-best-", quality: Int = 90): File = try {
    withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "best-posters").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 86_400_000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        val file = File.createTempFile(prefix, ".webp", dir)
        try {
            file.outputStream().use { check(bitmap.compress(format, quality, it)) }
            file
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }
} finally {
    bitmap.recycle()
}

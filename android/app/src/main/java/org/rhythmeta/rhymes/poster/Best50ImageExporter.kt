package org.rhythmeta.rhymes.poster

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.content.res.AssetManager
import android.util.Log
import androidx.annotation.ColorInt
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.withClip
import coil.imageLoader
import coil.request.ImageRequest
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.BestPosterGrid.CANVAS_WIDTH
import org.rhythmeta.rhymes.BestPosterGrid.CARD_HEIGHT
import org.rhythmeta.rhymes.BestPosterGrid.CARD_WIDTH
import org.rhythmeta.rhymes.BestPosterGrid.CREDIT
import org.rhythmeta.rhymes.BestPosterGrid.FOOTER_HEIGHT
import org.rhythmeta.rhymes.BestPosterGrid.OUTPUT_SCALE
import org.rhythmeta.rhymes.BestPosterGrid.OUTPUT_WIDTH
import org.rhythmeta.rhymes.BestPosterGrid.cardLeft
import org.rhythmeta.rhymes.BestPosterGrid.cardTop
import org.rhythmeta.rhymes.BestPosterGrid.sectionHeight
import org.rhythmeta.rhymes.R

/** Native Canvas implementation of the approved Best Studio export design. */
internal object Best50ImageExporter {
    suspend fun renderToCache(
        context: Context,
        state: BestPoster,
        userName: String?,
        version: String?,
        darkTheme: Boolean,
        serverLabel: String,
        avatarModel: Any? = null,
        exportConfiguration: BestSettings,
    ): File? = withContext(Dispatchers.Default) {
        try {
            val labels = Labels(
                player = userName?.trim()?.takeIf(String::isNotEmpty)
                    ?: context.getString(R.string.default_profile_name),
                version = listOfNotNull(version?.takeIf(String::isNotBlank), serverLabel).joinToString(" · "),
                newSection = context.getString(R.string.best50_export_new_title),
                oldSection = context.getString(R.string.best50_export_old_title),
                ranks = context.getString(R.string.best50_export_rank_distribution),
                stars = context.getString(R.string.best50_export_dx_star_distribution),
                noData = context.getString(R.string.best50_empty),
                noScores = context.getString(R.string.best50_export_no_scores),
                emptyDescription = context.getString(R.string.best50_export_empty_description),
                filterSummary = Best50ExportFilterSummaryLabels(
                    filterTitle = context.getString(R.string.best50_export_filter_title),
                    configurationTitle = context.getString(R.string.best50_export_configuration_title),
                    theoreticalTitle = context.getString(R.string.best50_theoretical),
                    defaultConstant = context.getString(R.string.best50_export_constant_default),
                    fittedConstant = context.getString(R.string.best50_export_constant_fitted),
                    versionConstant = context.getString(R.string.best50_export_constant_version),
                    groupLabels = mapOf(
                        "difficulty" to context.getString(R.string.best50_export_filter_difficulty),
                        "level" to context.getString(R.string.best50_export_filter_level),
                        "genre" to context.getString(R.string.best50_export_filter_category),
                        "type" to context.getString(R.string.best50_export_filter_type),
                        "rank" to context.getString(R.string.best50_export_filter_rank),
                        "stars" to context.getString(R.string.best50_export_filter_dx_stars),
                        "fc" to context.getString(R.string.best50_export_filter_fc),
                        "fs" to context.getString(R.string.best50_export_filter_fs),
                    ),
                ),
            )
            val avatar = loadAvatar(context, avatarModel)
            try {
                val bitmap = Renderer(
                    state,
                    darkTheme,
                    labels,
                    context.assets,
                    avatar,
                    exportConfiguration,
                ).render()
                encodePoster(context, bitmap)
            } finally {
                avatar?.recycle()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: OutOfMemoryError) {
            Log.e("Best50ImageExporter", "Not enough memory to render Best image", error)
            null
        } catch (error: Exception) {
            Log.e("Best50ImageExporter", "Could not render Best image", error)
            null
        }
    }

    private suspend fun loadAvatar(context: Context, model: Any?): Bitmap? {
        if (model == null) return null
        return try {
            val request = ImageRequest.Builder(context)
                .data(model)
                .size(ceil(64f * OUTPUT_SCALE).toInt())
                .allowHardware(false)
                .build()
            // Coil owns its cached bitmap; recycle only our independent export copy.
            context.imageLoader.execute(request).drawable
                ?.toBitmap(config = Bitmap.Config.ARGB_8888)
                ?.copy(Bitmap.Config.ARGB_8888, false)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.w("Best50ImageExporter", "Could not load profile avatar", error)
            null
        }
    }

    private data class Labels(
        val player: String,
        val version: String,
        val newSection: String,
        val oldSection: String,
        val ranks: String,
        val stars: String,
        val noData: String,
        val noScores: String,
        val emptyDescription: String,
        val filterSummary: Best50ExportFilterSummaryLabels,
    )

    private class Renderer(
        private val state: BestPoster,
        private val darkTheme: Boolean,
        private val labels: Labels,
        assets: AssetManager,
        private val avatar: Bitmap?,
        private val exportConfiguration: BestSettings,
    ) : PosterPainter(assets, darkTheme, PosterStyle.MAI_BEST) {
        private val entries = state.recent + state.old
        private val distributions = Best50ExportDistributionCalculator.calculate(entries)
        private val filterSummary = Best50ExportFilterSummary.layout(
            exportConfiguration,
            labels.filterSummary,
            { value, size, weight -> measure(value, size, weight) },
        )

        fun render(): Bitmap {
            val sections = listOf(
                ExportSection(labels.newSection, NewAccent, state.recent, true),
                ExportSection(labels.oldSection, OldAccent, state.old, false),
            ).filter { it.entries.isNotEmpty() }
            val leadIn = if (entries.isEmpty()) 0 else 24
            val emptyHeight = if (entries.isEmpty()) 240 else 0
            val sectionTop = filterSummary?.let { it.backgroundBottom + 24f } ?: (HEADER_HEIGHT + leadIn).toFloat()
            val height = sectionTop + sections.sumOf { sectionHeight(it.entries.size) } + emptyHeight + FOOTER_HEIGHT
            val bitmap = createBitmap(OUTPUT_WIDTH, (height * OUTPUT_SCALE).roundToInt())
            try {
                val canvas = Canvas(bitmap)
                canvas.scale(OUTPUT_SCALE, OUTPUT_SCALE)
                canvas.drawColor(palette.background)
                val rowCenter = (165f + (filterSummary?.top ?: HEADER_HEIGHT.toFloat())) / 2f
                drawHeader(canvas, filterSummary?.backgroundBottom ?: HEADER_HEIGHT.toFloat(), rowCenter)
                drawFilterSummary(canvas)
                drawBestRings(canvas, CANVAS_WIDTH.toFloat())
                var top = sectionTop
                sections.forEach { section ->
                    drawSection(canvas, section, top)
                    top += sectionHeight(section.entries.size)
                }
                if (entries.isEmpty()) {
                    drawText(
                        canvas,
                        labels.noScores,
                        CANVAS_WIDTH / 2f,
                        sectionTop + 90f,
                        25f,
                        palette.secondary,
                        600,
                        Paint.Align.CENTER
                    )
                    drawText(
                        canvas,
                        labels.emptyDescription,
                        CANVAS_WIDTH / 2f,
                        sectionTop + 128f,
                        14f,
                        palette.secondary,
                        align = Paint.Align.CENTER,
                        maxWidth = CANVAS_WIDTH - 88f
                    )
                }
                drawFooter(canvas, height - 78f)
                return bitmap
            } catch (error: Throwable) {
                bitmap.recycle()
                throw error
            }
        }

        private fun drawHeader(canvas: Canvas, backgroundBottom: Float, rowCenter: Float) {
            paint.shader = RadialGradient(
                CANVAS_WIDTH * .83f,
                HEADER_HEIGHT * .55f,
                CANVAS_WIDTH * .7f,
                intArrayOf(palette.headerGlow, palette.header),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, CANVAS_WIDTH.toFloat(), backgroundBottom, paint)
            paint.shader = null
            canvas.withClip(0f, 0f, CANVAS_WIDTH.toFloat(), HEADER_HEIGHT.toFloat()) {
                drawText(
                    this,
                    entries.size.toString().padStart(2, '0'),
                    CANVAS_WIDTH - 73f,
                    198f,
                    218f,
                    withAlpha(palette.accent, .055f),
                    800,
                    Paint.Align.RIGHT,
                    tracking = -18f
                )
            }
            drawText(
                canvas,
                "DX RATING",
                CANVAS_WIDTH - 49f,
                58f,
                12f,
                palette.accent,
                600,
                Paint.Align.RIGHT,
                tracking = 2.5f
            )
            fillRoundRect(canvas, 44f, 54f, 64f, 64f, withAlpha(palette.accent, .094f), 20f)
            if (avatar != null) {
                val destination = RectF(44f, 54f, 108f, 118f)
                val clip = Path().apply { addRoundRect(destination, 20f, 20f, Path.Direction.CW) }
                canvas.withClip(clip) {
                    paint.color = Color.WHITE
                    paint.isFilterBitmap = true
                    drawBitmap(avatar, centerCropSource(avatar.width, avatar.height), destination, paint)
                }
            } else {
                fillCircle(canvas, 76f, 78f, 7f, palette.accent)
                canvas.drawArc(RectF(60f, 90f, 92f, 114f), 180f, 180f, true, paint)
            }
            drawText(canvas, labels.player, 126f, 86f, 29f, palette.primary, 700, maxWidth = 430f)
            drawText(canvas, labels.version, 126f, 108f, 11f, palette.secondary, 500, maxWidth = 540f)
            val total = state.rating.toInt().toString()
            applyText(94f, Color.WHITE, 800)
            val totalWidth = measureApplied(total, -5f)
            val totalLeft = CANVAS_WIDTH - 42f - totalWidth
            paint.shader = ratingShader(state.rating.toInt(), totalLeft, totalLeft + totalWidth)
            drawWithTracking(canvas, total, totalLeft, 145f, -5f)
            paint.shader = null
            strokeLine(canvas, 44f, 165f, CANVAS_WIDTH - 44f, 165f, withAlpha(palette.accent, .17f))
            val newRating = state.recent.sumOf { it.rating.toInt() }.toString()
            val oldRating = state.old.sumOf { it.rating.toInt() }.toString()
            val summary = "B${state.recent.size} $newRating B${state.old.size} $oldRating"
            val summaryBaseline = rowCenter - inkBounds(summary, 20f, 700).exactCenterY()
            fillCircle(canvas, 49f, rowCenter, 3.5f, NewAccent)
            drawText(canvas, "B${state.recent.size}", 62f, summaryBaseline, 20f, NewAccent, 700)
            drawText(canvas, newRating, 120f, summaryBaseline, 20f, palette.primary, 700, tracking = -.5f)
            strokeLine(canvas, 234f, rowCenter - 10.5f, 234f, rowCenter + 10.5f, withAlpha(palette.accent, .17f))
            fillCircle(canvas, 263f, rowCenter, 3.5f, OldAccent)
            drawText(canvas, "B${state.old.size}", 276f, summaryBaseline, 20f, OldAccent, 700)
            drawText(canvas, oldRating, 336f, summaryBaseline, 20f, palette.primary, 700, tracking = -.5f)
            drawDistribution(canvas, distributions.ranks, labels.ranks, 558f, stars = false, centerY = rowCenter)
            drawDistribution(canvas, distributions.dxStars, labels.stars, 1001f, stars = true, centerY = rowCenter)
        }

        private fun drawFilterSummary(canvas: Canvas) {
            val summary = filterSummary ?: return
            strokeLine(canvas, 44f, summary.top, CANVAS_WIDTH - 44f, summary.top, withAlpha(palette.accent, .17f))
            summary.texts.forEach { run ->
                val foreground = when (run.tone) {
                    Best50ExportFilterTone.Primary -> palette.primary
                    Best50ExportFilterTone.Secondary -> palette.secondary
                    Best50ExportFilterTone.Basic -> color("#4eae79")
                    Best50ExportFilterTone.Advanced -> color("#b58b3c")
                    Best50ExportFilterTone.Expert -> color("#d67580")
                    Best50ExportFilterTone.Master -> color("#9d7bcc")
                    Best50ExportFilterTone.Remaster -> color("#ad91c5")
                    Best50ExportFilterTone.Ap -> color("#b49a5c")
                    Best50ExportFilterTone.Fc -> color("#79a57b")
                    Best50ExportFilterTone.Fdx -> color("#c68e49")
                    Best50ExportFilterTone.Fs -> color("#879fbd")
                }
                var value = run.text
                var left = run.x
                // Keep the separator and value in one layout run so they wrap together.
                val separator = " / "
                if (value.startsWith(separator)) {
                    drawText(canvas, separator, left, run.baseline, run.size, palette.primary, run.weight)
                    left += measure(separator, run.size, run.weight)
                    value = value.removePrefix(separator)
                }
                drawText(canvas, value, left, run.baseline, run.size, foreground, run.weight)
            }
        }

        private fun drawDistribution(
            canvas: Canvas,
            distribution: Best50ExportDistribution,
            title: String,
            x: Float,
            stars: Boolean,
            centerY: Float,
        ) {
            val width = 415f
            fun legend(size: Float): List<LegendItem> {
                var row = 0
                var cursor = 0f
                return distribution.buckets.map { bucket ->
                    val label = if (stars) "${bucket.key} ★" else bucket.key
                    val value = "$label · ${bucket.count}"
                    val itemWidth = 10f + measure(value, size, 500)
                    if (cursor > 0 && cursor + itemWidth > width) {
                        row++
                        cursor = 0f
                    }
                    LegendItem(value, bucketColor(bucket.key, stars), cursor, row).also {
                        cursor += itemWidth + 13f
                    }
                }
            }
            var size = 9f
            var items = legend(size)
            if ((items.lastOrNull()?.row ?: 0) > 1) {
                size = 8f
                items = legend(size)
            }
            fun baseline(item: LegendItem): Float = if (items.last().row == 0) 210f else 204f + item.row * 12f
            var inkTop = minOf(187f, 180f + inkBounds(title, 9f, 600).top)
            var inkBottom = 195f
            val emptyLabel = if (stars) labels.noData else labels.noScores
            if (items.isEmpty()) {
                val bounds = inkBounds(emptyLabel, 9f, 400)
                inkTop = minOf(inkTop, 210f + bounds.top)
                inkBottom = maxOf(inkBottom, 210f + bounds.bottom)
            } else {
                items.forEach { item ->
                    val bounds = inkBounds(item.text, size, 500)
                    inkTop = minOf(inkTop, baseline(item) + bounds.top, baseline(item) - 5.5f)
                    inkBottom = maxOf(inkBottom, baseline(item) + bounds.bottom, baseline(item) - .5f)
                }
            }
            canvas.save()
            try {
                canvas.translate(0f, centerY - (inkTop + inkBottom) / 2f)
                drawText(canvas, title, x, 180f, 9f, palette.secondary, 600)
                fillRoundRect(canvas, x, 187f, width, 8f, palette.line, 4f)
                val clip = Path().apply {
                    addRoundRect(RectF(x, 187f, x + width, 195f), 4f, 4f, Path.Direction.CW)
                }
                canvas.withClip(clip) {
                    var offset = 0f
                    distribution.buckets.forEachIndexed { index, bucket ->
                        val segmentWidth = if (index == distribution.buckets.lastIndex) width - offset else width * bucket.proportion
                        fillRoundRect(this, x + offset, 187f, segmentWidth, 8f, bucketColor(bucket.key, stars))
                        if (index > 0) strokeLine(this, x + offset, 187f, x + offset, 195f, palette.header)
                        offset += segmentWidth
                    }
                }
                if (items.isEmpty()) {
                    drawText(canvas, emptyLabel, x, 210f, 9f, palette.subtle)
                } else {
                    items.forEach { item ->
                        fillCircle(canvas, x + item.x + 2.5f, baseline(item) - 3f, 2.5f, item.color)
                        drawText(canvas, item.text, x + item.x + 10f, baseline(item), size, palette.secondary, 500)
                    }
                }
            } finally {
                canvas.restore()
            }
        }

        private fun bucketColor(key: String, stars: Boolean): Int = if (stars) {
            StarColors[key.toInt()]
        } else {
            RankColors[Best50ExportDistributionCalculator.rankOrder.indexOf(key)]
        }

        private fun drawSection(canvas: Canvas, section: ExportSection, top: Float) {
            val baseline = top + 35f
            val captionBaseline = top + 48f
            applyText(27f, palette.primary, 700)
            val ratingBounds = Rect().also {
                paint.getTextBounds("0123456789", 0, 10, it)
            }
            applyText(8f, palette.secondary, 500)
            val caption = "NEW RATING OLD RATING"
            val captionBounds = Rect().also {
                paint.getTextBounds(caption, 0, caption.length, it)
            }
            val groupTop = baseline + ratingBounds.top
            val groupBottom = captionBaseline + captionBounds.bottom
            val groupHeight = groupBottom - groupTop
            fillRoundRect(canvas, 44f, groupTop, 4f, groupHeight, section.accent, 2f)
            val titleWidth = measure(section.title, 30f, 700)
            val titleBounds = Rect().also {
                paint.getTextBounds(section.title, 0, section.title.length, it)
            }
            val titleBaseline = (groupTop + groupBottom) / 2 - titleBounds.exactCenterY()
            drawText(canvas, section.title, 60f, titleBaseline, 30f, palette.primary, 700)
            val count = "B${section.entries.size}"
            val countWidth = maxOf(54f, measure(count, 16f, 700) + 20f)
            val countLeft = 60f + titleWidth + 15f
            fillRoundRect(
                canvas,
                countLeft,
                groupTop,
                countWidth,
                groupHeight,
                withAlpha(section.accent, .086f),
                7f
            )
            applyText(16f, section.accent, 700)
            val countBounds = Rect().also {
                paint.getTextBounds(count, 0, count.length, it)
            }
            drawText(
                canvas,
                count,
                countLeft + countWidth / 2,
                (groupTop + groupBottom) / 2 - countBounds.exactCenterY(),
                16f,
                section.accent,
                700,
                Paint.Align.CENTER
            )
            drawText(
                canvas,
                section.entries.sumOf { it.rating.toInt() }.toString(),
                CANVAS_WIDTH - 44f,
                baseline,
                27f,
                palette.primary,
                700,
                Paint.Align.RIGHT,
                tracking = -.5f
            )
            drawText(
                canvas,
                if (section.isNew) "NEW RATING" else "OLD RATING",
                CANVAS_WIDTH - 45f,
                captionBaseline,
                8f,
                palette.secondary,
                500,
                Paint.Align.RIGHT,
                tracking = 1.4f
            )
            val stats = requireNotNull(Best50StatsCalculator.calculate(section.entries))
            val averages = listOf(
                Triple(
                    CANVAS_WIDTH - 776f,
                    posterDecimal(stats.averageConstant, 2),
                    "AVG. CONSTANT"
                ),
                Triple(CANVAS_WIDTH - 628f, posterDecimal(stats.averageAchievement, 4) + "%", "AVG. ACHIEVEMENT"),
                Triple(
                    CANVAS_WIDTH - 480f,
                    if (stats.hasDxData) posterDecimal(stats.dxAchievement, 2) + "%" else "—",
                    "AVG. DX SCORE"
                ),
                Triple(
                    CANVAS_WIDTH - 340f,
                    if (stats.hasDxData) "${stats.dxStars} ★" else "—",
                    "AVG. DX STARS"
                ),
                Triple(
                    CANVAS_WIDTH - 188f,
                    posterDecimal(
                        section.entries.sumOf { it.rating.toInt() }.toDouble() / section.entries.size,
                        1
                    ),
                    "AVG. RATING"
                ),
            )
            averages.forEach { (right, value, label) ->
                drawText(canvas, value, right, baseline, 15f, palette.secondary, 600, Paint.Align.RIGHT)
                drawText(
                    canvas,
                    label,
                    right,
                    captionBaseline,
                    7.5f,
                    palette.secondary,
                    align = Paint.Align.RIGHT,
                    tracking = .8f
                )
            }
            section.entries.forEachIndexed { index, entry ->
                drawSongCard(
                    canvas,
                    entry,
                    cardLeft(index),
                    cardTop(top, index)
                )
            }
        }

        private fun drawSongCard(canvas: Canvas, entry: BestPosterEntry, left: Float, top: Float) {
            val difficulty = difficultyColor(entry.difficulty)
            fillRoundRect(canvas, left, top, CARD_WIDTH, CARD_HEIGHT, palette.card, 12f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = .8f
            paint.color = palette.line
            canvas.drawRoundRect(RectF(left, top, left + CARD_WIDTH, top + CARD_HEIGHT), 12f, 12f, paint)
            paint.style = Paint.Style.FILL
            fillRoundRect(canvas, left, top + 14f, 3f, JACKET_SIZE.toFloat(), difficulty, 1.5f)
            drawJacket(canvas, entry, left + 11f, top + 14f)
            val textLeft = left + 102f
            drawText(
                canvas,
                entry.title,
                textLeft,
                top + 24f,
                12f,
                palette.primary,
                650,
                maxWidth = CARD_WIDTH - 112f
            )
            drawText(
                canvas,
                posterDecimal(entry.achievement, 4) + "%",
                textLeft,
                top + 49f,
                20f,
                palette.primary,
                750,
                tracking = -.65f
            )
            val levelWidth = badge(
                canvas,
                posterDecimal(entry.constant, 1),
                textLeft,
                top + 70f,
                difficulty,
                withAlpha(difficulty, .106f)
            )
            drawText(canvas, "→", textLeft + levelWidth + 7f, top + 70f, 13f, palette.primary, 800)
            val ratingText = entry.rating.toInt().toString()
            applyText(14f, palette.primary, 750)
            val ratingBounds = Rect().also { paint.getTextBounds(ratingText, 0, ratingText.length, it) }
            // Center the visible digits on the difficulty badge, rather than sharing a baseline.
            val ratingBaseline = top + 67f - ratingBounds.exactCenterY()
            drawText(
                canvas,
                ratingText,
                textLeft + levelWidth + 24f,
                ratingBaseline,
                14f,
                palette.primary,
                750
            )
            var badgeLeft = textLeft
            entry.play.combo?.takeIf(String::isNotBlank)?.let { fc ->
                val isAp = fc.startsWith("AP")
                badgeLeft += badge(
                    canvas,
                    fc,
                    badgeLeft,
                    top + 90f,
                    color(if (isAp) "#bf9b58" else "#79a57b"),
                    withAlpha(color(if (isAp) "#c3a366" else "#7caa7e"), .094f)
                ) + 4f
            }
            entry.play.sync?.takeIf(String::isNotBlank)?.let { fs ->
                val isFdx = fs.startsWith("FDX")
                val display = fs
                badgeLeft += badge(
                    canvas,
                    display,
                    badgeLeft,
                    top + 90f,
                    color(
                        if (isFdx) {
                            if (darkTheme) "#e8a957" else "#c6802e"
                        } else "#879fbd"
                    ),
                    withAlpha(color(if (isFdx) "#d99236" else "#8ba7c3"), if (isFdx) .122f else .102f)
                ) + 4f
            }
            if (entry.dxScore > 0 && entry.maxDxScore > 0) {
                val stars = dxStars(entry.dxScore, entry.maxDxScore)
                if (stars > 0) {
                    val tint = when (stars) {
                        1, 2 -> if (darkTheme) 0xFF33BF33 else 0xFF196839
                        3, 4 -> if (darkTheme) 0xFFFF9900 else 0xFFA14600
                        else -> if (darkTheme) 0xFFFFD700 else 0xFF715900
                    }.toInt()
                    badgeLeft += badge(
                        canvas,
                        "$stars ★",
                        badgeLeft,
                        top + 90f,
                        tint,
                        withAlpha(tint, .11f)
                    ) + 7f
                }
            }
            val dxText =
                if (entry.dxScore > 0 && entry.maxDxScore > 0) "${entry.dxScore} / ${entry.maxDxScore}"
                else "— / ${entry.maxDxScore.takeIf { it > 0 } ?: "—"}"
            val dxWidth = measure(dxText, 8f)
            val remaining = left + CARD_WIDTH - 10f - badgeLeft
            val dxSize = if (dxWidth > remaining) (8f * remaining / dxWidth).coerceAtLeast(6f) else 8f
            drawText(canvas, dxText, badgeLeft, top + 90f, dxSize, palette.secondary, maxWidth = remaining)
        }

        private fun drawJacket(canvas: Canvas, entry: BestPosterEntry, left: Float, top: Float) {
            val destination = RectF(left, top, left + JACKET_SIZE, top + JACKET_SIZE)
            val jacket = entry.jacketPath?.let { decodePosterCover(it, JACKET_SIZE * OUTPUT_SCALE) }
            try {
                canvas.withClip(
                    Path().apply {
                        addRoundRect(destination, 7f, 7f, Path.Direction.CW)
                    }
                ) {
                    if (jacket == null) {
                        fillRoundRect(this, left, top, JACKET_SIZE.toFloat(), JACKET_SIZE.toFloat(), palette.wash)
                        drawText(
                            this,
                            "♪",
                            left + JACKET_SIZE / 2f,
                            top + 49f,
                            26f,
                            palette.subtle,
                            align = Paint.Align.CENTER
                        )
                    } else {
                        paint.shader = null
                        paint.color = Color.WHITE
                        paint.isFilterBitmap = true
                        drawBitmap(jacket, centerCropSource(jacket.width, jacket.height), destination, paint)
                    }
                    fillRoundRect(
                        this,
                        left,
                        top + JACKET_SIZE - 20f,
                        JACKET_SIZE.toFloat(),
                        20f,
                        color("#d4222222")
                    )
                    drawText(
                        this,
                        entry.rank,
                        left + JACKET_SIZE / 2f,
                        top + JACKET_SIZE - 6f,
                        12f,
                        color(if (entry.achievement >= 100) "#f3ddb0" else "#f3e8cf"),
                        800,
                        Paint.Align.CENTER,
                        tracking = .7f
                    )
                }
            } finally {
                jacket?.recycle()
            }
            if (entry.songId > 0) {
                val id = entry.songId.toString()
                val idWidth = measure(id, 8f, 650) + 9f
                fillRoundRect(canvas, left + 4f, top + 4f, idWidth, 16f, color("#e6222222"), 4f)
                drawText(canvas, id, left + 4f + idWidth / 2, top + 15f, 8f, Color.WHITE, 650, Paint.Align.CENTER)
            }
            val type = if (entry.play.chartType.equals("dx", ignoreCase = true)) "DX" else "STD"
            val typeWidth = if (type == "DX") 20f else 24f
            fillRoundRect(
                canvas,
                left + JACKET_SIZE - typeWidth - 4f,
                top + 4f,
                typeWidth,
                16f,
                color("#e6222222"),
                4f
            )
            drawText(
                canvas,
                type,
                left + JACKET_SIZE - typeWidth / 2 - 4f,
                top + 15f,
                7.5f,
                color(if (type == "DX") "#f3d298" else "#b6d3e1"),
                800,
                Paint.Align.CENTER
            )
        }

        private fun badge(
            canvas: Canvas,
            value: String,
            x: Float,
            baseline: Float,
            @ColorInt foreground: Int,
            @ColorInt background: Int
        ): Float {
            val width = measure(value, 8f, 700) + 10f
            fillRoundRect(canvas, x, baseline - 10f, width, 14f, background, 3f)
            drawText(canvas, value, x + 5f, baseline, 8f, foreground, 700)
            return width
        }

        private fun drawFooter(canvas: Canvas, top: Float) {
            strokeLine(canvas, 44f, top, CANVAS_WIDTH - 44f, top, palette.line)
            drawText(canvas, CREDIT, 44f, top + 35f, 12f, palette.accent, 600, tracking = .3f)
            drawText(canvas, "DESIGNED BY SHIKOCHIN", 44f, top + 53f, 7.5f, palette.secondary, 500, tracking = 2f)
            drawText(
                canvas,
                labels.version,
                CANVAS_WIDTH - 44f,
                top + 34f,
                9f,
                palette.secondary,
                align = Paint.Align.RIGHT
            )
            drawText(
                canvas,
                LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT)),
                CANVAS_WIDTH - 44f,
                top + 52f,
                8f,
                palette.subtle,
                align = Paint.Align.RIGHT,
                tracking = .8f
            )
        }

        private fun ratingShader(rating: Int, left: Float, right: Float): Shader {
            val values = when {
                rating >= 15_000 -> listOf("#d4808d", "#c5a76b", "#91af70", "#71aaa0", "#7f9db9", "#ab8eae")
                rating >= 14_500 ->
                    if (darkTheme) listOf("#d8e3dc", "#f6fbf5", "#9eafa6")
                    else listOf("#7b958e", "#abbfb0", "#6f8d82")
                rating >= 14_000 -> listOf("#b7944c", "#d2b478", "#ae8b41")
                else -> listOf(ratingColor(rating), ratingColor(rating))
            }
            return LinearGradient(
                left,
                60f,
                maxOf(left + 1, right),
                145f,
                values.map(::color).toIntArray(),
                null,
                Shader.TileMode.CLAMP
            )
        }
    }

    private data class ExportSection(
        val title: String,
        @ColorInt val accent: Int,
        val entries: List<BestPosterEntry>,
        val isNew: Boolean
    )

    private data class LegendItem(
        val text: String,
        @ColorInt val color: Int,
        val x: Float,
        val row: Int
    )

    @ColorInt
    private fun difficultyColor(difficulty: String): Int = color(
        when {
            difficulty.contains("remaster", ignoreCase = true) ||
                difficulty.contains("re:master", ignoreCase = true) -> "#b09acb"
            difficulty.contains("master", ignoreCase = true) -> "#9d7bcc"
            difficulty.contains("expert", ignoreCase = true) -> "#e27782"
            difficulty.contains("advanced", ignoreCase = true) -> "#e2a142"
            else -> "#4eae79"
        }
    )

    private fun ratingColor(rating: Int): String = when {
        rating >= 13_000 -> "#9aa9b2"
        rating >= 12_000 -> "#bc8f70"
        rating >= 10_000 -> "#a08ac4"
        rating >= 7_000 -> "#d48c86"
        rating >= 4_000 -> "#c1ab5e"
        rating >= 2_000 -> "#76a98d"
        rating >= 1_000 -> "#7da1c1"
        else -> "#9fa9a4"
    }

    private const val JACKET_SIZE = 80
    private const val HEADER_HEIGHT = 220
    private val NewAccent = color("#cb907d")
    private val OldAccent = color("#75a18e")
    private val RankColors = listOf(
        "#c28a9e",
        "#c3a164",
        "#a08abb",
        "#829fc0",
        "#74a79d",
        "#94a57b",
        "#b39c83",
        "#9d99ad",
        "#879aa8",
        "#a3978f",
        "#99929e",
        "#878592",
        "#7d8087",
        "#686c74"
    ).map(::color)
    private val StarColors = listOf(
        "#8a909b",
        "#829eb9",
        "#77a8ac",
        "#a1ad7c",
        "#c4a465",
        "#cb936e",
        "#cb936e"
    ).map(::color)
}

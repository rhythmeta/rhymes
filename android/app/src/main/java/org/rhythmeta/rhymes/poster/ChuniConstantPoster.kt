package org.rhythmeta.rhymes.poster

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.ColorInt
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel
import org.rhythmeta.rhymes.ui.catalog.FAVORITES_ONLY_LABEL
import org.rhythmeta.rhymes.ui.catalog.songScope
import org.rhythmeta.rhymes.ui.catalog.SongScope
import org.rhythmeta.rhymes.ui.catalog.worldsEnd
import org.rhythmeta.rhymes.ui.components.displayName

internal object ChuniConstantPoster {
    fun render(
        context: Context, profile: Profile, catalog: InstalledCatalog, sections: List<ConstantSection>,
        filter: CatalogFilters, includeScores: Boolean, darkTheme: Boolean, worldsEnd: Boolean,
    ): Bitmap {
        val ongeki = profile.game == Game.ONGEKI
        val sorted = if (!includeScores) sections else sections.map { section ->
            section.copy(charts = section.charts.sortedByDescending { it.score ?: -1 })
        }
        val entries = sorted.flatMap { it.charts }
        val played = entries.count { it.score != null }
        val labels = Labels(
            title = if (worldsEnd) appString(R.string.text_we_constant_table) else appString(R.string.text_chart_constants),
            charts = appString(R.string.text_charts_detail), groups = if (worldsEnd) appString(R.string.text_star_groups) else appString(R.string.text_constant_groups),
            songs = appString(R.string.text_songs_detail_message), generated = appString(R.string.text_generated_on), played = appString(R.string.text_played, played, entries.size),
            ranks = appString(R.string.best50_export_rank_distribution), combo = appString(if (ongeki) R.string.text_fc_ab_distribution else R.string.text_fc_aj_distribution),
            chain = appString(if (ongeki) R.string.text_fb_distribution else R.string.text_full_chain_distribution),
            difficulty = appString(R.string.text_difficulty_distribution), filters = appString(R.string.text_chart_filters), unplayed = appString(R.string.text_not_played),
            noScores = appString(R.string.best50_export_no_scores), empty = appString(R.string.text_no_charts_match_these_filters),
        )
        val version = if (worldsEnd) "WORLD'S END" else catalog.filterVersions.lastOrNull().orEmpty()
        val range = if (filter.minLevel % 1 == 0.0 && filter.maxLevel % 1 == 0.0)
            "${filter.minLevel.toInt()}~${filter.maxLevel.toInt()}"
        else String.format(Locale.ROOT, "%.1f~%.1f", filter.minLevel, filter.maxLevel)
        return Renderer(
            range, sorted, played, includeScores, catalog, darkTheme, labels,
            listOf(version, profile.server.displayName).filter(String::isNotBlank).joinToString(" · "),
            posterFilters(filter), worldsEnd, ongeki, context.assets,
        ).render()
    }

    private data class PosterFilter(val label: String, val value: String = "")

    private fun posterFilters(filter: CatalogFilters) = buildList {
        if (filter.favoritesOnly) add(PosterFilter(FAVORITES_ONLY_LABEL))
        if (filter.songScope != SongScope.CURRENT) add(PosterFilter(filter.songScope.label))
        if (filter.categories.isNotEmpty()) add(PosterFilter(appString(R.string.best50_export_filter_category), filter.categories.sorted().joinToString(" / ")))
        if (filter.versions.isNotEmpty()) add(PosterFilter(appString(R.string.text_version), filter.versions.sorted().joinToString(" / ")))
    }

    private data class Labels(
        val title: String,
        val charts: String,
        val groups: String,
        val songs: String,
        val generated: String,
        val played: String,
        val ranks: String,
        val combo: String,
        val chain: String,
        val difficulty: String,
        val filters: String,
        val unplayed: String,
        val noScores: String,
        val empty: String,
    )

    private data class FilterPart(
        val label: String,
        val value: String,
        val labelWidth: Float,
        val valueWidth: Float,
    )

    private class Renderer(
        private val rangeLabel: String,
        private val sections: List<ConstantSection>,
        private val playedCount: Int,
        private val includeScores: Boolean,
        private val catalog: InstalledCatalog,
        private val darkTheme: Boolean,
        private val labels: Labels,
        private val versionLine: String,
        private val filterParts: List<PosterFilter>,
        private val worldsEnd: Boolean,
        private val ongeki: Boolean,
        assets: AssetManager,
    ) : PosterPainter(assets, darkTheme) {
        private val entries = sections.flatMap(ConstantSection::charts)
        private val dateLabel = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT))
        private val rangeText = if (worldsEnd) "★1–5" else rangeLabel.replace('~', '–')

        private val filterLeft: Float by lazy {
            max(127f, 44f + measure(labels.filters, 11f, 650) + 24f)
        }
        private val filterLines: List<List<FilterPart>> by lazy { wrapFilterParts() }
        private val headerHeight = if (filterLines.isEmpty()) 248f else 304f + (filterLines.size - 1) * 19f
        private val sectionsTop = headerHeight + 26f
        private val height = posterHeight()
        private val outputScale = minOf(
            OUTPUT_SCALE,
            MAX_WEBP_EDGE / height,
            sqrt(MAX_OUTPUT_PIXELS / (WIDTH * height)),
        )

        fun render(): Bitmap {
            val bitmap = createBitmap(
                (WIDTH * outputScale).roundToInt().coerceAtLeast(1),
                (height * outputScale).roundToInt().coerceAtLeast(1),
            )
            val canvas = Canvas(bitmap)
            canvas.drawColor(palette.background)
            canvas.scale(outputScale, outputScale)
            drawHeader(canvas)
            var top = sectionsTop
            sections.forEach { section ->
                drawSection(canvas, section, top)
                top += sectionHeight(section.charts.size)
            }
            if (sections.isEmpty()) {
                drawEmptyState(canvas)
                top += EMPTY_STATE_HEIGHT
            }
            drawFooter(canvas, top)
            return bitmap
        }

        // --- Header -------------------------------------------------------------------------

        private fun drawHeader(canvas: Canvas) {
            canvas.save()
            canvas.clipRect(0f, 0f, WIDTH, headerHeight)
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                1212f,
                116f,
                1000f,
                intArrayOf(palette.headerGlow, palette.header),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, WIDTH, headerHeight, paint)
            paint.shader = null
            drawText(
                canvas,
                entries.size.toString(),
                1414f,
                181f,
                205f,
                withAlpha(palette.accent, .045f),
                800,
                Paint.Align.RIGHT,
                tracking = -14f,
            )
            canvas.restore()

            // The rings belong to the header wash and continue past it; draw them before the
            // foreground text so the range and title always stay on top.
            drawConstantRings(canvas)
            drawText(canvas, labels.title, 43f, 112f, 64f, palette.primary, 750, tracking = -2f, maxWidth = 700f)
            drawText(canvas, versionLine, 44f, 140f, 10f, palette.secondary, maxWidth = 900f)
            drawText(canvas, if (worldsEnd) "WORLD'S END" else "CHART CONSTANT", 1415f, 47f, 10f, palette.accent, 600, Paint.Align.RIGHT, 2.5f)
            val rangeSize = min(94f, 600f / max(1f, measure(rangeText, 94f, 800)) * 94f)
            drawText(canvas, rangeText, 1415f, 135f, rangeSize, palette.primary, 800, Paint.Align.RIGHT, -6f)
            strokeLine(canvas, 44f, 165f, 1416f, 165f, palette.line, .8f)

            if (worldsEnd) drawWeAccentDot(canvas, 49f, 198f, 3.5f) else fillCircle(canvas, 49f, 198f, 3.5f, palette.green)
            drawText(canvas, entries.size.toString(), 62f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(canvas, labels.charts, 62f, 226f, 9f, palette.secondary, maxWidth = 135f)
            strokeLine(canvas, 200f, 187f, 200f, 227f, palette.line, .8f)
            val groupCount = if (sections.isEmpty()) "0" else sections.size.toString().padStart(2, '0')
            drawText(canvas, groupCount, 231f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(canvas, labels.groups, 231f, 226f, 9f, palette.secondary, maxWidth = 105f)
            strokeLine(canvas, 340f, 187f, 340f, 227f, palette.line, .8f)
            val primaryValue = if (includeScores) {
                val percent = if (entries.isEmpty()) 0.0 else playedCount * 100.0 / entries.size
                String.format(Locale.ROOT, "%.1f%%", percent)
            } else {
                entries.distinctBy { it.song.id }.size.toString()
            }
            drawText(canvas, primaryValue, 372f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(
                canvas,
                if (includeScores) labels.played else labels.songs,
                372f,
                226f,
                9f,
                palette.secondary,
                maxWidth = 195f,
            )
            if (includeScores) {
                drawDistribution(canvas, entries.size, labels.ranks, 580f, 380f, rankBuckets(entries))
                if (playedCount == 0) drawText(canvas, labels.noScores, 580f, 223f, 9f, palette.subtle)
                drawDistribution(canvas, entries.size, labels.combo, 1002f, 194f, comboBuckets(entries))
                drawDistribution(canvas, entries.size, labels.chain, 1222f, 194f, chainBuckets(entries))
            } else {
                strokeLine(canvas, 514f, 187f, 514f, 227f, palette.line, .8f)
                drawText(canvas, dateLabel, 546f, 206f, 30f, palette.primary, 750, tracking = -.8f)
                drawText(canvas, labels.generated, 546f, 226f, 9f, palette.secondary)
                drawDistribution(
                    canvas, entries.size,
                    if (worldsEnd) appString(R.string.text_star_distribution) else labels.difficulty,
                    900f,
                    516f,
                    if (worldsEnd) starBuckets(entries) else difficultyBuckets(entries),
                )
            }
            if (filterLines.isNotEmpty()) drawFilterSummary(canvas)
        }

        private fun drawFilterSummary(canvas: Canvas) {
            strokeLine(canvas, 44f, 248f, 1416f, 248f, palette.line, .8f)
            drawText(canvas, labels.filters, 44f, 280f, 11f, palette.primary, 650, maxWidth = 150f)
            filterLines.forEachIndexed { row, parts ->
                var cursor = filterLeft
                val baseline = 280f + 19f * row
                parts.forEach { part ->
                    val labelText = if (part.value.isEmpty()) part.label else part.label + "："
                    drawText(canvas, labelText, cursor, baseline, 10f, palette.secondary, 500)
                    if (part.value.isNotEmpty()) {
                        drawText(
                            canvas,
                            part.value,
                            cursor + part.labelWidth,
                            baseline,
                            10f,
                            palette.primary,
                            600,
                            maxWidth = RIGHT_EDGE - (cursor + part.labelWidth),
                        )
                    }
                    cursor += part.labelWidth + part.valueWidth + FILTER_GAP
                }
            }
        }

        private fun wrapFilterParts(): List<List<FilterPart>> {
            if (filterParts.isEmpty()) return emptyList()
            val separator = "："
            val lines = mutableListOf<MutableList<FilterPart>>()
            var current = mutableListOf<FilterPart>()
            var cursor = filterLeft
            filterParts.forEach { part ->
                val label = if (part.value.isEmpty()) part.label else part.label + separator
                val labelWidth = measure(label, 10f, 500)
                if (current.isNotEmpty() && cursor + labelWidth > RIGHT_EDGE) {
                    lines += current
                    current = mutableListOf()
                    cursor = filterLeft
                }
                val maxValueWidth = max(0f, RIGHT_EDGE - cursor - labelWidth)
                val valueWidth = if (part.value.isEmpty()) 0f else min(measure(part.value, 10f, 600), maxValueWidth)
                if (current.isNotEmpty() && cursor + labelWidth + valueWidth > RIGHT_EDGE) {
                    lines += current
                    current = mutableListOf()
                    cursor = filterLeft
                }
                val finalMaxValue = max(0f, RIGHT_EDGE - cursor - labelWidth)
                val finalValueWidth = if (part.value.isEmpty()) 0f else min(measure(part.value, 10f, 600), finalMaxValue)
                current += FilterPart(part.label, part.value, labelWidth, finalValueWidth)
                cursor += labelWidth + finalValueWidth + FILTER_GAP
            }
            if (current.isNotEmpty()) lines += current
            return lines
        }

        private fun rankBuckets(items: List<ConstantEntry>): List<Bucket> =
            ChuniPosterStats.rankBucketsFor(items) { it.best?.result?.rank?.name }
                .map { Bucket(it.key, it.color, it.count) }

        private fun comboBuckets(items: List<ConstantEntry>): List<Bucket> =
            (if (ongeki) ONGEKI_COMBO_COLORS else COMBO_COLORS).map { (label, color) -> Bucket(label, color, items.count { it.best?.combo == label }) }

        private fun chainBuckets(items: List<ConstantEntry>): List<Bucket> =
            (if (ongeki) listOf("FB") else listOf("金 FC", "铂 FC", "彩 FC")).map { label ->
                Bucket(gameLabel(label), CHAIN_COLORS.getValue(label), items.count { it.best?.sync == label })
            }

        private fun difficultyBuckets(items: List<ConstantEntry>): List<Bucket> =
            DIFFICULTY_COLORS.map { (label, color) ->
                Bucket(label, color, items.count { it.chart.difficulty.equals(label, true) })
            }.filter { it.count > 0 }

        private fun starBuckets(items: List<ConstantEntry>): List<Bucket> =
            STAR_COLORS.map { (label, color) ->
                Bucket(label, color, items.count { it.tick == label.last().digitToInt() })
            }.filter { it.count > 0 }

        private fun drawWeAccentDot(canvas: Canvas, x: Float, y: Float, radius: Float) {
            paint.style = Paint.Style.FILL
            paint.shader = android.graphics.LinearGradient(
                x - radius, y - radius, x + radius, y + radius,
                WE_ACCENT_COLORS, null, Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(x, y, radius, paint)
            paint.shader = null
        }

        // --- Sections and cards -------------------------------------------------------------

        private fun drawSection(canvas: Canvas, section: ConstantSection, top: Float) {
            val sectionHeight = sectionHeight(section.charts.size)
            strokeLine(canvas, 44f, top, 1416f, top, palette.line, .8f)
            if (worldsEnd) {
                paint.style = Paint.Style.FILL
                paint.shader = android.graphics.LinearGradient(
                    44f, top + 23f, 47f, top + 59f,
                    WE_ACCENT_COLORS, null, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(44f, top + 23f, 47f, top + 59f, paint)
                paint.shader = null
            } else {
                fillRoundRect(canvas, RectF(44f, top + 23f, 47f, top + 59f), palette.green, 1.5f)
            }
            drawText(canvas, section.label, 57f, top + 53f, 35f, palette.primary, 750, tracking = -1.4f)
            drawText(canvas, appString(R.string.text_charts, section.charts.size), 58f, top + 76f, 10f, palette.secondary)
            if (includeScores) drawVerticalRanks(canvas, section.charts, top, sectionHeight)
            section.charts.forEachIndexed { index, entry ->
                drawCell(
                    canvas,
                    entry,
                    172f + index % COLUMNS * COLUMN_PITCH,
                    top + 22f + index / COLUMNS * rowHeight(),
                )
            }
        }

        private fun drawVerticalRanks(canvas: Canvas, items: List<ConstantEntry>, top: Float, height: Float) {
            val buckets = rankBuckets(items).toMutableList()
            val unplayed = items.count { it.score == null }
            if (unplayed > 0) buckets += Bucket(labels.unplayed, palette.subtle, unplayed)
            drawRankBars(canvas, buckets, items.size, top, height)
        }

        private fun drawCell(canvas: Canvas, entry: ConstantEntry, x: Float, y: Float) {
            val played = entry.score != null
            val destination = RectF(x, y, x + JACKET_SIZE, y + JACKET_SIZE)
            val jacket = catalog.localCover(entry)?.let { decodePosterCover(it, JACKET_SIZE * outputScale) }
            try {
                canvas.withClip(Path().apply { addRoundRect(destination, 6f, 6f, Path.Direction.CW) }) {
                    rect(this, x, y, JACKET_SIZE, JACKET_SIZE, palette.wash)
                    if (jacket != null) {
                        paint.isFilterBitmap = true
                        drawBitmap(jacket, centerCropSource(jacket.width, jacket.height), destination, paint)
                    } else {
                        drawText(this, "♪", x + JACKET_SIZE / 2f, y + 58f, 25f, palette.subtle, 500, Paint.Align.CENTER)
                    }
                    if (includeScores && played) {
                        rect(this, x, y + 75f, JACKET_SIZE, 19f, withAlpha(0xFF17191D.toInt(), .84f))
                        drawText(
                            this,
                            requireNotNull(entry.best).result.rank.name,
                            x + 47f,
                            y + 88.5f,
                            12f,
                            palette.rankOnJacket,
                            800,
                            Paint.Align.CENTER,
                            .5f,
                        )
                    }
                }
            } finally {
                jacket?.recycle()
            }
            drawDifficultyBadge(canvas, entry, x, y)
            drawText(canvas, entry.title, x, y + 110f, 10.2f, palette.primary, 600, maxWidth = JACKET_SIZE)
            if (!includeScores) return
            if (played) {
                drawText(canvas, formatGrouped(requireNotNull(entry.score)), x, y + 129f, 13.3f, palette.primary, 750, tracking = -.35f)
            } else {
                drawText(canvas, labels.unplayed, x, y + 129f, 11f, palette.subtle, 500, maxWidth = JACKET_SIZE)
            }
            if (!played) return
            var badgeX = x
            entry.best?.combo?.takeIf { it.isNotBlank() }?.let { label ->
                val color = when (label) {
                    "AJC", "AB+" -> 0xFFBF9B58.toInt()
                    "AJ", "AB" -> 0xFFB89B3C.toInt()
                    else -> palette.green
                }
                badgeX += drawBadge(canvas, label, badgeX, y + 145f, color) + 4f
            }
            entry.best?.sync?.takeIf { it.isNotBlank() }?.let { label ->
                val color = when (label) {
                    "彩 FC" -> if (darkTheme) 0xFFC99CF2.toInt() else 0xFFAD78D4.toInt()
                    "金 FC" -> if (darkTheme) 0xFFE8A957.toInt() else 0xFFC6802E.toInt()
                    else -> 0xFF879FBD.toInt()
                }
                drawBadge(canvas, gameLabel(label), badgeX, y + 145f, color)
            }
        }

        private fun drawDifficultyBadge(canvas: Canvas, entry: ConstantEntry, x: Float, y: Float) {
            if (entry.chart.type.equals("we", ignoreCase = true)) {
                val label = entry.marker ?: "？"
                val width = measure(label, 7f, 800) + 9f
                val left = x + JACKET_SIZE - width - 4f
                fillRoundRect(canvas, RectF(left, y + 4f, left + width, y + 18f), withAlpha(0xFF17191D.toInt(), .86f), 3f)
                drawText(canvas, label, left + width / 2f, y + 14.2f, 7f, WE_MARKER_INK, 800, Paint.Align.CENTER, .2f)
                return
            }
            val full = entry.chart.difficulty.uppercase(Locale.ROOT)
            val short = DIFFICULTY_SHORT[full] ?: full.take(3)
            val label = if (measure(full, 6.4f, 800) <= 30f) full else short
            val width = measure(label, 6.4f, 800) + 9f
            val left = x + JACKET_SIZE - width - 4f
            fillRoundRect(canvas, RectF(left, y + 4f, left + width, y + 18f), withAlpha(0xFF17191D.toInt(), .86f), 3f)
            drawText(
                canvas,
                label,
                left + width / 2f,
                y + 14.2f,
                6.4f,
                DIFFICULTY_INK[full] ?: palette.primary,
                800,
                Paint.Align.CENTER,
                .2f,
            )
        }

        private fun drawBadge(canvas: Canvas, label: String, x: Float, baseline: Float, @ColorInt color: Int): Float {
            val width = measure(label, 8f, 700) + 9f
            fillRoundRect(canvas, RectF(x, baseline - 10f, x + width, baseline + 4f), withAlpha(color, .10f), 3f)
            drawText(canvas, label, x + 4.5f, baseline, 8f, color, 700)
            return width
        }

        // --- Footer / empty state -----------------------------------------------------------

        private fun drawEmptyState(canvas: Canvas) {
            drawText(canvas, labels.empty, WIDTH / 2f, sectionsTop + 85f, 18f, palette.secondary, 500, Paint.Align.CENTER)
        }

        private fun drawFooter(canvas: Canvas, top: Float) {
            strokeLine(canvas, 44f, top + 5f, 1416f, top + 5f, palette.line, .8f)
            drawText(canvas, "made with rhymes", 44f, top + 41f, 12f, palette.accent, 650, tracking = .2f)
            drawText(canvas, "DESIGNED BY SHIKOCHIN", 44f, top + 59f, 7.5f, palette.secondary, 500, tracking = 2f)
            drawText(canvas, versionLine, 1416f, top + 40f, 9f, palette.secondary, 500, Paint.Align.RIGHT)
            drawText(canvas, dateLabel, 1416f, top + 58f, 8f, palette.subtle, 500, Paint.Align.RIGHT, .8f)
        }

        // --- Geometry -----------------------------------------------------------------------

        private fun rowHeight(): Float = if (includeScores) 165f else 129f

        private fun sectionHeight(count: Int): Float = ceil(count / COLUMNS.toFloat()) * rowHeight() + 28f

        private fun posterHeight(): Float =
            sectionsTop + sections.sumOf { sectionHeight(it.charts.size).toDouble() }.toFloat() +
                (if (sections.isEmpty()) EMPTY_STATE_HEIGHT else 0f) + FOOTER_HEIGHT
    }

    private const val WIDTH = 1460f
    private const val RIGHT_EDGE = WIDTH - 44f
    private const val OUTPUT_WIDTH = 3840f
    private const val OUTPUT_SCALE = OUTPUT_WIDTH / WIDTH
    private const val MAX_WEBP_EDGE = 16383f
    private const val MAX_OUTPUT_PIXELS = 56_000_000f
    private const val COLUMNS = 12
    private const val COLUMN_PITCH = 104.5f
    private const val JACKET_SIZE = 94f
    private const val FILTER_GAP = 28f
    private const val EMPTY_STATE_HEIGHT = 195f
    private const val FOOTER_HEIGHT = 88f

    private val COMBO_COLORS = mapOf(
        "AJC" to 0xFFC2682F.toInt(),
        "AJ" to 0xFFB89B3C.toInt(),
        "FC" to 0xFF6FA578.toInt(),
    )

    private val ONGEKI_COMBO_COLORS = mapOf(
        "AB+" to 0xFFC2682F.toInt(),
        "AB" to 0xFFB89B3C.toInt(),
        "FC" to 0xFF6FA578.toInt(),
    )

    private val CHAIN_COLORS = mapOf(
        "FB" to 0xFF879FBD.toInt(),
        "彩 FC" to 0xFFAA78CC.toInt(),
        "金 FC" to 0xFFB09155.toInt(),
        "铂 FC" to 0xFF93A3B6.toInt(),
    )

    private val DIFFICULTY_COLORS = mapOf(
        "BASIC" to 0xFF4EAE79.toInt(),
        "ADVANCED" to 0xFFE2A142.toInt(),
        "EXPERT" to 0xFFE27782.toInt(),
        "MASTER" to 0xFF9D7BCC.toInt(),
        "LUNATIC" to 0xFF929DAE.toInt(),
        "ULTIMA" to 0xFFBD4B62.toInt(),
    )

    private val DIFFICULTY_INK = mapOf(
        "BASIC" to 0xFF9FDCB1.toInt(),
        "ADVANCED" to 0xFFF2C879.toInt(),
        "EXPERT" to 0xFFF4A3AB.toInt(),
        "MASTER" to 0xFFC9ADEA.toInt(),
        "LUNATIC" to 0xFFE2E8F0.toInt(),
        "ULTIMA" to 0xFFF08C9D.toInt(),
    )

    private val STAR_COLORS = mapOf(
        "★1" to 0xFF7FA1A3.toInt(),
        "★2" to 0xFF9AA87E.toInt(),
        "★3" to 0xFFC2A469.toInt(),
        "★4" to 0xFFC08D7A.toInt(),
        "★5" to 0xFFB06A8F.toInt(),
    )

    private val WE_ACCENT_COLORS = intArrayOf(
        0xFF65B94A.toInt(),
        0xFFE6BD31.toInt(),
        0xFFE34A47.toInt(),
        0xFF9A50C9.toInt(),
        0xFF5D5D66.toInt(),
        0xFF4AA8C2.toInt(),
    )

    private val WE_MARKER_INK = 0xFFE6A3C2.toInt()

    private val DIFFICULTY_SHORT = mapOf(
        "BASIC" to "BSC",
        "ADVANCED" to "ADV",
        "EXPERT" to "EXP",
        "MASTER" to "MAS",
        "ULTIMA" to "ULT",
        "LUNATIC" to "LUN",
    )
}

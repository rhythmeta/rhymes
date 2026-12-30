package org.rhythmeta.rhymes.poster

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.content.res.AssetManager
import androidx.annotation.ColorInt
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.poster.ConstantTableExportLayout.COLUMNS
import org.rhythmeta.rhymes.poster.ConstantTableExportLayout.COLUMN_STRIDE
import org.rhythmeta.rhymes.poster.ConstantTableExportLayout.JACKET_SIZE
import org.rhythmeta.rhymes.poster.ConstantTableExportLayout.WIDTH
import org.rhythmeta.rhymes.ui.catalog.FAVORITES_ONLY_LABEL
import org.rhythmeta.rhymes.ui.catalog.songScope
import org.rhythmeta.rhymes.ui.catalog.SongScope
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.profile.automaticVersion

internal object MaiConstantPoster {
    fun render(
        context: Context, profile: Profile, catalog: InstalledCatalog, sections: List<ConstantSection>,
        filter: CatalogFilters, includeScores: Boolean, darkTheme: Boolean,
    ): Bitmap {
        val entries = sections.flatMap { it.charts }
        val isUtage = entries.any { it.isUtage }
        val played = entries.count { it.achievement != null }
        val labels = Labels(
            title = if (isUtage) appString(R.string.text_utage_constant_table) else appString(R.string.text_chart_constants),
            version = listOf(profile.automaticVersion(catalog.versions), profile.server.displayName)
                .filter(String::isNotBlank).joinToString(" · "),
            charts = appString(R.string.text_charts_detail), groups = appString(R.string.text_constant_groups), songs = appString(R.string.text_songs_detail_message), generated = appString(R.string.text_generated_on),
            played = appString(R.string.text_played, played, entries.size), types = appString(R.string.text_chart_type), utageBadge = "宴",
            ranks = appString(R.string.best50_export_rank_distribution), combo = appString(R.string.text_fc_ap_distribution), sync = appString(R.string.text_sync_distribution),
            filters = appString(R.string.text_chart_filters), unplayed = appString(R.string.text_not_played),
            sectionCount = { appString(R.string.text_charts, it) }, empty = appString(R.string.text_no_constant_data),
        )
        return Renderer(
            filter.minLevel, filter.maxLevel, sections, includeScores, catalog, darkTheme, filter,
            labels, isUtage, context.assets,
        ).render()
    }

    private val ConstantEntry.achievement get() = (best?.result as? ResultValue.Mai)?.achievement
    private val ConstantEntry.isUtage get() = marker != null

    private data class Labels(
        val title: String,
        val version: String,
        val charts: String,
        val groups: String,
        val songs: String,
        val generated: String,
        val played: String,
        val types: String,
        val utageBadge: String,
        val ranks: String,
        val combo: String,
        val sync: String,
        val filters: String,
        val unplayed: String,
        val sectionCount: (Int) -> String,
        val empty: String,
    )

    private class Renderer(
        minLevel: Double,
        maxLevel: Double,
        sections: List<ConstantSection>,
        private val includeScores: Boolean,
        private val catalog: InstalledCatalog,
        private val darkTheme: Boolean,
        filters: CatalogFilters,
        private val labels: Labels,
        private val isUtage: Boolean,
        assets: AssetManager,
    ) : PosterPainter(assets, darkTheme, PosterStyle.MAI_CONSTANT, isUtage) {
        // Sorting is stable, so equal achievements retain the calculator's deterministic order.
        private val sections = sections.map { section ->
            if (includeScores) section.copy(charts = section.charts.sortedByDescending { it.achievement ?: -1.0 })
            else section
        }
        private val entries = this.sections.flatMap(ConstantSection::charts)
        private val rangeLabel = run {
            val lower = if (isUtage) entries.minOfOrNull { requireNotNull(it.chart.constant) } ?: minLevel else minLevel
            val upper = if (isUtage) entries.maxOfOrNull { requireNotNull(it.chart.constant) } ?: maxLevel else maxLevel
            if (lower == upper) posterDecimal(lower, 1) else "${posterDecimal(lower, 1)}–${posterDecimal(upper, 1)}"
        }
        private val date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT))
        private val filterParts = buildList {
            if (filters.favoritesOnly) add(FAVORITES_ONLY_LABEL)
            if (filters.songScope != SongScope.CURRENT) add(filters.songScope.label)
            if (filters.categories.isNotEmpty()) add(filters.categories.sorted().joinToString(" / "))
            if (filters.versions.isNotEmpty()) add(filters.versions.sorted().joinToString(" / "))
        }
        private val filterLines: List<String> by lazy {
            // Wrap long selections rather than silently dropping active criteria from the export.
            val lines = mutableListOf<String>()
            var current = ""
            filterParts.forEach { part ->
                part.split(" / ").forEach { value ->
                    val candidate = if (current.isEmpty()) value else "$current  /  $value"
                    if (measure(candidate, 10f, 500) > 1230f && current.isNotEmpty()) {
                        lines += current
                        current = value
                    } else current = candidate
                }
            }
            if (current.isNotEmpty()) lines += current
            lines
        }
        private val headerHeight get() = if (filterLines.isEmpty()) 248f else 304f + (filterLines.size - 1) * 19f
        private val rowHeight get() = ConstantTableExportLayout.rowHeight(includeScores)

        fun render(): Bitmap {
            val frames = ConstantTableExportLayout.sectionFrames(sections.map { it.charts.size }, includeScores)
            val height = headerHeight + 26f + (frames.lastOrNull()?.bottom ?: 195f) + 88f
            // WebP caps each dimension at 16383. Keep usual tables at 4K and reduce only
            // very long ranges, also bounding the live ARGB allocation to about 224 MB.
            val outputScale = minOf(
                OUTPUT_SCALE,
                MAX_WEBP_EDGE / height,
                sqrt(MAX_OUTPUT_PIXELS / (WIDTH * height)),
            )
            val bitmap = createBitmap(
                (WIDTH * outputScale).roundToInt().coerceIn(1, MAX_WEBP_EDGE.toInt()),
                (height * outputScale).roundToInt().coerceIn(1, MAX_WEBP_EDGE.toInt()),
            )
            try {
                val canvas = Canvas(bitmap)
                canvas.scale(outputScale, outputScale)
                canvas.drawColor(palette.background)
                drawHeader(canvas)
                var top = headerHeight + 26f
                frames.forEachIndexed { index, frame ->
                    val rowTop = headerHeight + 26f + frame.y
                    if (frame.x == 0f) strokeLine(canvas, 44f, rowTop, 1416f, rowTop, palette.line, .8f)
                    canvas.withTranslation(frame.x, 0f) {
                        drawSection(this, sections[index], rowTop, frame.height)
                    }
                    top = rowTop + frame.height
                }
                if (sections.isEmpty()) {
                    drawText(canvas, labels.empty, WIDTH / 2f, top + 85f, 18f, palette.secondary, align = Paint.Align.CENTER)
                    top += 195f
                }
                drawFooter(canvas, top)
                return bitmap
            } catch (error: Throwable) {
                bitmap.recycle()
                throw error
            }
        }

        private fun drawHeader(canvas: Canvas) {
            paint.shader = RadialGradient(
                1212f, 116f, 1000f,
                intArrayOf(color(if (isUtage) {
                    if (darkTheme) "#392731" else "#f2dfe7"
                } else if (darkTheme) "#252b33" else "#e8e8e8"), palette.header),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), headerHeight, paint)
            paint.shader = null
            canvas.withClip(0f, 0f, WIDTH.toFloat(), headerHeight) {
                drawText(this, entries.size.toString(), 1414f, 181f, 205f, withAlpha(palette.accent, .045f), 800, Paint.Align.RIGHT, -14f)
            }
            // The rings belong to the poster background and continue beyond the header.
            // Draw them before foreground content so labels and chart artwork stay unobscured.
            drawConstantRings(canvas)
            drawText(canvas, labels.title, 43f, 112f, 64f, palette.primary, 750, tracking = -2f, maxWidth = 700f)
            drawText(canvas, labels.version, 44f, 140f, 10f, palette.secondary)
            drawText(canvas, if (isUtage) "UTAGE CHART CONSTANT" else "CHART CONSTANT", 1415f, 47f, 10f, palette.accent, 600, Paint.Align.RIGHT, 2.5f)
            val rangeSize = min(94f, 600f / max(1f, measure(rangeLabel, 94f, 800)) * 94f)
            drawText(canvas, rangeLabel, 1415f, 135f, rangeSize, palette.primary, 800, Paint.Align.RIGHT, -3f)
            strokeLine(canvas, 44f, 165f, 1416f, 165f, palette.line, .8f)
            fillCircle(canvas, 49f, 198f, 3.5f, palette.sectionAccent)
            drawText(canvas, entries.size.toString(), 62f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(canvas, labels.charts, 62f, 226f, 9f, palette.secondary, maxWidth = 135f)
            strokeLine(canvas, 200f, 187f, 200f, 227f, palette.line, .8f)
            drawText(canvas, sections.size.toString().padStart(2, '0'), 231f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(canvas, labels.groups, 231f, 226f, 9f, palette.secondary, maxWidth = 105f)
            strokeLine(canvas, 340f, 187f, 340f, 227f, palette.line, .8f)
            val played = entries.count { it.achievement != null }
            val primary = if (includeScores) "${posterDecimal(if (entries.isEmpty()) 0.0 else played * 100.0 / entries.size, 1)}%"
            else entries.distinctBy { it.song.id }.size.toString()
            drawText(canvas, primary, 372f, 206f, 30f, palette.primary, 750, tracking = -1.2f)
            drawText(canvas, if (includeScores) labels.played else labels.songs, 372f, 226f, 9f, palette.secondary, maxWidth = 195f)
            if (includeScores) {
                drawDistribution(canvas, entries.size, labels.ranks, 580f, 380f, rankBuckets(entries, includeUnplayed = false))
                drawDistribution(canvas, entries.size, labels.combo, 1002f, 194f, comboBuckets())
                drawDistribution(canvas, entries.size, labels.sync, 1222f, 194f, syncBuckets())
            } else {
                strokeLine(canvas, 514f, 187f, 514f, 227f, palette.line, .8f)
                drawText(canvas, date, 546f, 206f, 30f, palette.primary, 750, tracking = -.8f)
                drawText(canvas, labels.generated, 546f, 226f, 9f, palette.secondary)
                drawDistribution(canvas, entries.size, labels.types, 900f, 516f, chartTypeBuckets())
            }
            if (filterLines.isNotEmpty()) {
                strokeLine(canvas, 44f, 248f, 1416f, 248f, palette.line, .8f)
                drawText(canvas, labels.filters, 44f, 280f, 11f, palette.primary, 650, maxWidth = 150f)
                val left = max(127f, 44f + measure(labels.filters, 11f, 650) + 24f)
                filterLines.forEachIndexed { index, value ->
                    drawText(canvas, value, left, 280f + 19f * index, 10f, palette.secondary, 500, maxWidth = 1416f - left)
                }
            }
        }

        private fun chartTypeBuckets(): List<Bucket> = if (isUtage) {
            listOf(Bucket("UTAGE", palette.utage, entries.size))
        } else {
            listOf(
                Bucket("DX", color("#cb907d"), entries.count { it.chart.type.equals("dx", true) }),
                Bucket("STANDARD", color("#75a18e"), entries.count { !it.chart.type.equals("dx", true) }),
            )
        }

        private fun comboBuckets(): List<Bucket> = listOf(
            "AP+" to "#b88f4d", "AP" to "#d0b77e", "FC+" to "#75a18e", "FC" to "#a5bfab",
        ).map { (label, hex) -> Bucket(label, color(hex), entries.count { it.achievement != null && it.best?.combo == label }) }

        private fun syncBuckets(): List<Bucket> = listOf(
            "FDX+" to "#cb936e", "FDX" to "#c4a465", "FS+" to "#829fc0", "FS" to "#a8bace", "SYNC" to "#8a909b",
        ).map { (label, hex) -> Bucket(label, color(hex), entries.count { it.achievement != null && it.best?.sync == label }) }

        private fun rankBuckets(items: List<ConstantEntry>, includeUnplayed: Boolean): List<Bucket> = buildList {
            RankThresholds.forEach { (_, label, hex) ->
                add(Bucket(label, color(hex), items.count { entry ->
                    entry.achievement?.let { achievement -> rankLabel(achievement) == label } == true
                }))
            }
            if (includeUnplayed) add(Bucket(labels.unplayed, palette.subtle, items.count { it.achievement == null }))
        }.filter { it.count > 0 }

        private fun drawSection(canvas: Canvas, section: ConstantSection, top: Float, height: Float) {
            fillRoundRect(canvas, RectF(44f, top + 23f, 47f, top + 59f), palette.sectionAccent, 1.5f)
            drawText(canvas, section.label, 57f, top + 53f, 35f, palette.primary, 750, tracking = -1.4f)
            drawText(canvas, labels.sectionCount(section.charts.size), 58f, top + 76f, 10f, palette.secondary, maxWidth = 100f)
            if (includeScores) drawRankBars(canvas, rankBuckets(section.charts, includeUnplayed = true), section.charts.size, top, height)
            section.charts.forEachIndexed { index, entry ->
                drawCell(canvas, entry, 172f + index % COLUMNS * COLUMN_STRIDE, top + 22f + index / COLUMNS * rowHeight)
            }
        }

        private fun drawCell(canvas: Canvas, entry: ConstantEntry, x: Float, y: Float) {
            val played = entry.achievement != null
            val destination = RectF(x, y, x + JACKET_SIZE, y + JACKET_SIZE)
            val jacket = catalog.localCover(entry)?.let { decodePosterCover(it, JACKET_SIZE * OUTPUT_SCALE) }
            try {
                canvas.withClip(Path().apply { addRoundRect(destination, 6f, 6f, Path.Direction.CW) }) {
                    rect(this, x, y, JACKET_SIZE, JACKET_SIZE, palette.wash)
                    if (jacket != null) {
                        paint.color = Color.WHITE
                        paint.isFilterBitmap = true
                        drawBitmap(jacket, centerCropSource(jacket.width, jacket.height), destination, paint)
                    } else {
                        drawText(this, "♪", x + JACKET_SIZE / 2, y + 58f, 25f, palette.subtle, align = Paint.Align.CENTER)
                    }
                    // Unplayed covers remain entirely visible: only real scores receive the rank strip.
                    if (includeScores && played) {
                        rect(this, x, y + 75f, JACKET_SIZE, 19f, withAlpha(color("#17191d"), .84f))
                        drawText(this, rankLabel(requireNotNull(entry.achievement)), x + 47f, y + 88.5f, 12f, color("#f3ddb0"), 800, Paint.Align.CENTER, .5f)
                    }
                }
            } finally {
                jacket?.recycle()
            }
            if (entry.isUtage) {
                paint.style = Paint.Style.STROKE
                paint.color = palette.utage
                paint.strokeWidth = 1.5f
                canvas.drawRoundRect(destination, 6f, 6f, paint)
                paint.style = Paint.Style.FILL
                val kind = entry.marker?.trim()?.takeIf(String::isNotEmpty)
                val label = kind ?: labels.utageBadge
                drawChartBadge(canvas, label, x, y, withAlpha(color("#351f2b"), .91f), color("#f7c0dc"))
            } else {
                val isDx = entry.chart.type.equals("dx", true)
                drawChartBadge(canvas, if (isDx) "DX" else "STD", x, y, withAlpha(color("#17191d"), .86f),
                    color(if (isDx) "#f3d298" else "#b6d3e1"))
            }
            drawText(canvas, entry.song.title, x, y + 110f, 10.2f, palette.primary, 600, maxWidth = JACKET_SIZE)
            if (!includeScores) return
            if (played) {
                val value = posterDecimal(requireNotNull(entry.achievement), 4)
                drawText(canvas, value, x, y + 129f, 13.3f, palette.primary, 750, tracking = -.35f)
                val advance = measure(value, 13.3f, 750) - .35f * (value.length - 1)
                drawText(canvas, "%", x + advance, y + 129f, 8.5f, palette.secondary, 500)
            } else drawText(canvas, labels.unplayed, x, y + 129f, 11f, palette.subtle, 500, maxWidth = JACKET_SIZE)
            if (!played) return
            var badgeX = x
            entry.best?.combo?.takeIf(String::isNotBlank)?.let { label ->
                badgeX += badge(canvas, label, badgeX, y + 145f, if (label.startsWith("AP")) color("#bf9b58") else palette.green) + 4f
            }
            entry.best?.sync?.takeIf(String::isNotBlank)?.let { label ->
                badge(canvas, label, badgeX, y + 145f, color(if (label.startsWith("FDX")) {
                    if (darkTheme) "#e8a957" else "#c6802e"
                } else "#879fbd"))
            }
        }

        private fun drawChartBadge(
            canvas: Canvas,
            label: String,
            x: Float,
            y: Float,
            @ColorInt background: Int,
            @ColorInt foreground: Int,
        ) {
            applyText(7.4f, foreground, 800)
            val ink = Rect().also { paint.getTextBounds(label, 0, label.length, it) }
            val content = if (ink.width() > 75) ellipsized(label, 75f) else label
            paint.getTextBounds(content, 0, content.length, ink)
            val right = x + JACKET_SIZE - 4f
            val top = y + 4f
            val left = right - ink.width() - 10f
            fillRoundRect(canvas, RectF(left, top, right, top + ink.height() + 6f), background, 3f)
            applyText(7.4f, foreground, 800)
            canvas.drawText(content, left + 5f - ink.left, top + 3f - ink.top, paint)
        }

        private fun badge(canvas: Canvas, label: String, x: Float, baseline: Float, @ColorInt foreground: Int): Float {
            val width = measure(label, 8f, 700) + 9f
            fillRoundRect(canvas, RectF(x, baseline - 10f, x + width, baseline + 4f), withAlpha(foreground, .10f), 3f)
            drawText(canvas, label, x + 4.5f, baseline, 8f, foreground, 700)
            return width
        }

        private fun drawFooter(canvas: Canvas, top: Float) {
            strokeLine(canvas, 44f, top + 5f, 1416f, top + 5f, palette.line, .8f)
            drawText(canvas, "made with rhymes", 44f, top + 41f, 12f, palette.accent, 650, tracking = .2f)
            drawText(canvas, "DESIGNED BY SHIKOCHIN", 44f, top + 59f, 7.5f, palette.secondary, 500, tracking = 2f)
            drawText(canvas, labels.version, 1416f, top + 40f, 9f, palette.secondary, 500, Paint.Align.RIGHT)
            drawText(canvas, date, 1416f, top + 58f, 8f, palette.subtle, 500, Paint.Align.RIGHT, .8f)
        }


    }

    private fun rankLabel(achievement: Double): String = RankThresholds.first { achievement >= it.first }.second

    private const val OUTPUT_WIDTH = 3840
    private const val OUTPUT_SCALE = OUTPUT_WIDTH * 1f / WIDTH
    private const val MAX_WEBP_EDGE = 16383f
    private const val MAX_OUTPUT_PIXELS = 56_000_000f
    private val RankThresholds = listOf(
        Triple(100.5, "SSS+", "#c28a9e"), Triple(100.0, "SSS", "#c3a164"),
        Triple(99.5, "SS+", "#a08abb"), Triple(99.0, "SS", "#829fc0"),
        Triple(98.0, "S+", "#74a79d"), Triple(97.0, "S", "#94a57b"),
        Triple(94.0, "AAA", "#b39c83"), Triple(90.0, "AA", "#9d99ad"),
        Triple(80.0, "A", "#879aa8"), Triple(75.0, "BBB", "#a3978f"),
        Triple(70.0, "BB", "#99929e"), Triple(60.0, "B", "#878592"),
        Triple(50.0, "C", "#7d8087"), Triple(Double.NEGATIVE_INFINITY, "D", "#686c74"),
    )
}

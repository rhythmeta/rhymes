package org.rhythmeta.rhymes.poster

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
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
import org.rhythmeta.rhymes.BestPosterGrid.PADDING
import org.rhythmeta.rhymes.BestPosterGrid.cardLeft
import org.rhythmeta.rhymes.BestPosterGrid.cardTop
import org.rhythmeta.rhymes.BestPosterGrid.sectionHeight
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.core.localization.gameLabel

/** Shared score-based poster for CHUNITHM and ONGEKI. */
internal object BestTableImageExporter {
    suspend fun renderToCache(
        context: Context,
        game: Game, poster: BestPoster, settings: BestSettings, ceiling: Double?,
        version: String,
        serverLabel: String,
        userName: String?,
        avatarPath: String?,
        darkTheme: Boolean,
        date: LocalDate,
    ): File = withContext(Dispatchers.IO) {
        val renderer = Renderer(
            poster = poster, settings = settings, ongeki = game == Game.ONGEKI,
            filterText = ceiling?.let { settings.ongekiPosterFilters(it) }.orEmpty(),
            version = version,
            serverLabel = serverLabel,
            userName = userName.orEmpty(),
            avatarPath = avatarPath,
            date = date,
            darkTheme = darkTheme,
            appIcon = context.getDrawable(if (game == Game.ONGEKI) R.drawable.profile_ongekid else R.drawable.chuni_poster_avatar),
            assets = context.assets,
        )
        encodePoster(context, renderer.render())
    }

    private class Renderer(
        private val poster: BestPoster, private val settings: BestSettings,
        private val ongeki: Boolean, private val filterText: String,
        private val version: String,
        private val serverLabel: String,
        private val userName: String,
        private val avatarPath: String?,
        private val date: LocalDate,
        private val darkTheme: Boolean,
        private val appIcon: Drawable?,
        assets: AssetManager,
    ) : PosterPainter(assets, darkTheme) {
        private val entries = poster.recent + poster.old
        private val filters = settings.filters
        private val rating = poster.rating
        private val newSection = PosterSection(appString(R.string.best50_export_new_title), "N${settings.recent}", "NEW RATING", poster.recent, settings.recent, NEW_ACCENT)
        private val oldSection = PosterSection(appString(R.string.best50_export_old_title), "B${settings.old}", "OLD RATING", poster.old, settings.old, OLD_ACCENT)
        private val groups = buildList {
            add(newSection)
            add(oldSection)
            if (ongeki) add(PosterSection(appString(R.string.best_platinum_score), "P50", "PLATINUM RATING",
                poster.platinum, 50, 0xFF38A9BA.toInt()))
        }
        private val sections = groups.filter { it.entries.isNotEmpty() }
        private val hasFilter = if (ongeki) filterText.isNotEmpty() || settings.theoretical else filters.difficulties.isNotEmpty()
        private val headerBlockBottom = if (hasFilter) HEADER_HEIGHT else FILTER_TOP
        private val sectionsTop = headerBlockBottom + SECTION_GAP
        private val height = posterHeight()
        private val dateLabel = date.format(DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT))
        private val versionLine = listOf(version, serverLabel).filter(String::isNotBlank).joinToString(" · ")

        fun render(): Bitmap {
            val bitmap = createBitmap(OUTPUT_WIDTH, (height * OUTPUT_SCALE).roundToInt())
            val canvas = Canvas(bitmap)
            canvas.drawColor(palette.background)
            canvas.scale(OUTPUT_SCALE, OUTPUT_SCALE)
            drawHeader(canvas)
            if (hasFilter) drawFilterSummary(canvas)
            drawBestRings(canvas, LOGICAL_WIDTH)
            var top = sectionsTop
            sections.forEach { section ->
                drawSection(canvas, section, top)
                top += sectionHeight(section.entries.size)
            }
            if (sections.isEmpty()) drawEmptyState(canvas)
            drawFooter(canvas)
            return bitmap
        }

        // --- Header (0 – headerBlockBottom), including the optional filter summary band -----

        private fun drawHeader(canvas: Canvas) {
            canvas.save()
            canvas.clipRect(0f, 0f, LOGICAL_WIDTH, headerBlockBottom)
            // The wash is a radial glow behind the rating, clipped to the whole header block
            // (the filter summary below shares its tint when a filter is active).
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                LOGICAL_WIDTH * 0.83f,
                HEADER_CONTENT_HEIGHT * 0.55f,
                LOGICAL_WIDTH * 0.7f,
                palette.headerGlow,
                palette.header,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, LOGICAL_WIDTH, headerBlockBottom, paint)
            paint.shader = null

            // Oversized slot count, ghosted into the top-right corner.
            drawText(
                canvas,
                (entries.size + poster.platinum.size).toString(),
                LOGICAL_WIDTH - 73f,
                198f,
                218f,
                withAlpha(palette.ghost, 0.055f),
                weight = 800,
                align = Paint.Align.RIGHT,
                tracking = -18f,
            )
            canvas.restore()

            drawAvatar(canvas)
            drawText(canvas, userName.trim(), 126f, 86f, 29f, palette.primary, weight = 700, maxWidth = 430f)
            drawText(canvas, versionLine, 126f, 108f, 11f, palette.secondary, weight = 500, maxWidth = 540f)

            drawText(
                canvas,
                appString(R.string.text_player_rating),
                LOGICAL_WIDTH - 49f,
                58f,
                12f,
                palette.accent,
                weight = 600,
                align = Paint.Align.RIGHT,
                tracking = 2.5f,
            )
            drawRatingValue(canvas)
            strokeLine(canvas, PADDING, 165f, RIGHT_EDGE, 165f, withAlpha(palette.accent, 0.17f))

            drawSummaryPills(canvas)
            drawDistribution(canvas, ChuniPosterStats.rankBuckets(entries), appString(R.string.best50_export_rank_distribution), 558f)
            drawDistribution(canvas, ChuniPosterStats.constantBuckets(entries), appString(R.string.text_constant_distribution), 1001f)
        }

        private fun drawAvatar(canvas: Canvas) {
            // The white plate only shows through transparent avatars; the picture itself is
            // cover-fitted into the whole rounded square, so no avatar leaves a border.
            val plate = RectF(PADDING, 54f, PADDING + 64f, 118f)
            fillRoundRect(canvas, plate.left, plate.top, plate.width(), plate.height(), 20f, Color.WHITE)
            val clip = Path().apply { addRoundRect(plate, 20f, 20f, Path.Direction.CW) }
            val avatar = decodeAvatar()
            canvas.withClip(clip) {
                if (avatar != null) {
                    paint.isFilterBitmap = true
                    drawBitmap(avatar, centerCropSource(avatar.width, avatar.height), plate, paint)
                    avatar.recycle()
                } else {
                    appIcon?.let { icon ->
                        if (ongeki) icon.setTint(0xFFCF5185.toInt())
                        icon.setBounds(
                            plate.left.roundToInt(),
                            plate.top.roundToInt(),
                            plate.right.roundToInt(),
                            plate.bottom.roundToInt(),
                        )
                        icon.draw(this)
                    }
                }
            }
        }

        /**
         * Decodes the profile avatar at roughly [AVATAR_TARGET_PX], far more than the 64 pt plate
         * shows at 3840 px. A missing, empty or unreadable file returns null so [drawAvatar]
         * falls back to the app icon.
         */
        private fun decodeAvatar(): Bitmap? {
            val file = avatarPath?.takeIf(String::isNotBlank)?.let(::File)?.takeIf { it.isFile } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (bounds.outWidth / (sampleSize * 2) >= AVATAR_TARGET_PX && bounds.outHeight / (sampleSize * 2) >= AVATAR_TARGET_PX) {
                sampleSize *= 2
            }
            return runCatching {
                BitmapFactory.decodeFile(
                    file.path,
                    BitmapFactory.Options().apply { inSampleSize = sampleSize },
                )
            }.getOrNull()
        }

        private fun drawRatingValue(canvas: Canvas) {
            val text = fixed(rating, if (ongeki) 3 else 2)
            val size = 94f
            val weight = 800
            val tracking = -5f
            val baseline = 145f
            val width = measure(text, size, weight, tracking)
            val left = LOGICAL_WIDTH - 42f - width
            applyText(size, Color.WHITE, weight)
            val gradient = if (ongeki) RatingBadgeColors.ongeki(rating, darkTheme) else RatingBadgeColors.chunithmPoster(rating, darkTheme)
            paint.shader = LinearGradient(
                left,
                baseline - size * 0.9f,
                if (gradient.vertical) left else left + max(width, 1f),
                baseline,
                gradient.colors.toIntArray(),
                null,
                Shader.TileMode.CLAMP,
            )
            drawWithTracking(canvas, text, left, baseline, tracking)
            paint.shader = null
        }

        private fun drawSummaryPills(canvas: Canvas) {
            if (ongeki) {
                val baseline = ROW_CENTRE + inkMid("N10 3.524", 18f, 700)
                groups.forEachIndexed { index, group ->
                    val x = 49f + index * 166f
                    fillCircle(canvas, x, ROW_CENTRE, 3.5f, group.accent)
                    drawText(canvas, group.badge, x + 12f, baseline, 18f, group.accent, weight = 700)
                    drawText(canvas, sectionRating(group), x + 61f, baseline, 18f, palette.primary, weight = 700)
                }
                return
            }
            // The pill row and both distribution bars share the band between the header rule
            // (165) and the filter hairline (228), so everything is centred on 196.5.
            val baseline = ROW_CENTRE + inkMid("N20 16.56", 20f, 700)
            fillCircle(canvas, 49f, ROW_CENTRE, 3.5f, NEW_ACCENT)
            drawText(canvas, newSection.badge, 62f, baseline, 20f, NEW_ACCENT, weight = 700)
            drawText(canvas, fixed(ChuniPosterStats.sectionAverage(newSection.entries, newSection.slotCount), 2), 120f, baseline, 20f, palette.primary, weight = 700, tracking = -0.5f)
            strokeLine(canvas, 234f, ROW_CENTRE - 10.5f, 234f, ROW_CENTRE + 10.5f, withAlpha(palette.accent, 0.17f))
            fillCircle(canvas, 263f, ROW_CENTRE, 3.5f, OLD_ACCENT)
            drawText(canvas, oldSection.badge, 276f, baseline, 20f, OLD_ACCENT, weight = 700)
            drawText(canvas, fixed(ChuniPosterStats.sectionAverage(oldSection.entries, oldSection.slotCount), 2), 336f, baseline, 20f, palette.primary, weight = 700, tracking = -0.5f)
        }

        private fun drawDistribution(canvas: Canvas, buckets: List<ChuniPosterStats.Bucket>, title: String, positionX: Float) {
            val total = buckets.sumOf(ChuniPosterStats.Bucket::count)
            // Legend: 9 px while it fits two rows, 8 px once it needs a third (maimaid's rule).
            val wideLayout = legendItems(buckets, 9f)
            val compact = wideLayout.lastOrNull()?.row?.let { it > 1 } == true
            val items = if (compact) legendItems(buckets, 8f) else wideLayout
            val legendSize = if (compact) 8f else 9f
            val singleRow = items.all { it.row == 0 }
            val legendBaseline = { item: LegendItem -> if (singleRow) 210f else 204f + item.row * 12f }

            // Centre "label + bar + legend" on the pill band so the bar, the pills and the
            // axis between the two rules all sit on the same line.
            val top = minOf(
                LABEL_BASELINE - inkAscent(title, 9f, 600),
                BAR_TOP,
                items.minOfOrNull { legendBaseline(it) - 5.5f } ?: BAR_TOP,
            )
            val bottom = maxOf(
                BAR_TOP + BAR_HEIGHT,
                items.maxOfOrNull { legendBaseline(it) + 0.5f } ?: BAR_TOP,
            )
            val shift = ROW_CENTRE - (top + bottom) / 2f

            canvas.save()
            canvas.translate(0f, shift)
            drawText(canvas, title, positionX, LABEL_BASELINE, 9f, palette.secondary, weight = 600)

            canvas.save()
            canvas.clipPath(Path().apply { addRoundRect(RectF(positionX, BAR_TOP, positionX + DISTRIBUTION_WIDTH, BAR_TOP + BAR_HEIGHT), 4f, 4f, Path.Direction.CW) })
            fillRoundRect(canvas, positionX, BAR_TOP, DISTRIBUTION_WIDTH, BAR_HEIGHT, 4f, palette.line)
            var offset = 0f
            buckets.forEachIndexed { index, bucket ->
                val segment = if (index == buckets.lastIndex) DISTRIBUTION_WIDTH - offset else DISTRIBUTION_WIDTH * bucket.count / total
                paint.style = Paint.Style.FILL
                paint.shader = null
                paint.color = bucket.color
                canvas.drawRect(positionX + offset, BAR_TOP, positionX + offset + segment, BAR_TOP + BAR_HEIGHT, paint)
                if (index > 0) strokeLine(canvas, positionX + offset, BAR_TOP, positionX + offset, BAR_TOP + BAR_HEIGHT, palette.header)
                offset += segment
            }
            canvas.restore()

            if (total == 0) {
                // Rank/constant buckets are only empty when the whole profile is empty.
                drawText(canvas, "—", positionX, 210f, 9f, palette.subtle)
                canvas.restore()
                return
            }

            items.forEach { item ->
                val itemBaseline = legendBaseline(item)
                fillCircle(canvas, positionX + item.offset + 2.5f, itemBaseline - 3f, 2.5f, item.color)
                drawText(canvas, item.text, positionX + item.offset + 10f, itemBaseline, legendSize, palette.secondary, weight = 500)
            }
            canvas.restore()
        }

        private fun legendItems(buckets: List<ChuniPosterStats.Bucket>, size: Float): List<LegendItem> {
            var row = 0
            var cursor = 0f
            return buckets.map { bucket ->
                val text = "${bucket.key} · ${bucket.count}"
                val itemWidth = 10f + measure(text, size, 500)
                if (cursor > 0f && cursor + itemWidth > DISTRIBUTION_WIDTH) {
                    row += 1
                    cursor = 0f
                }
                LegendItem(text, bucket.color, cursor, row).also { cursor += itemWidth + 13f }
            }
        }

        // --- Filter summary (228 – 292), only drawn when a filter is active ------------------

        private fun drawFilterSummary(canvas: Canvas) {
            strokeLine(canvas, PADDING, FILTER_TOP, RIGHT_EDGE, FILTER_TOP, withAlpha(palette.accent, 0.17f))
            if (ongeki) {
                val title = if (settings.theoretical) R.string.best110_theoretical else R.string.best50_export_filter_title
                drawText(canvas, appString(title), 58f, if (filterText.isEmpty()) 264f else 251f, 12f, palette.primary, weight = 650)
                drawText(canvas, filterText, 58f, 276f, 11f, palette.primary, weight = 500, maxWidth = RIGHT_EDGE - 58f)
                return
            }
            drawText(canvas, appString(R.string.best50_export_filter_title), 58f, 251f, 12f, palette.primary, weight = 650)

            // Row 2: the user's selected difficulty filters, low → high, each in its own colour
            // and with the slashes in the primary text colour (ULTIMA is striped, like the app).
            val rowTwo = 276f
            var cursor = 58f
            cursor += drawText(canvas, appString(R.string.best50_export_filter_difficulty), cursor, rowTwo, 9.5f, palette.secondary, weight = 500) + 8f
            filters.difficulties.map(::posterDifficulty)
                .sortedBy { difficultyOrder(it.lowercase(Locale.ROOT)) }
                .forEachIndexed { index, difficulty ->
                    val key = difficulty.lowercase(Locale.ROOT)
                    if (index > 0) cursor += drawText(canvas, " / ", cursor, rowTwo, 11f, palette.primary, weight = 500)
                    cursor += if (key == "ultima") {
                        drawStripedText(canvas, key.uppercase(Locale.ROOT), cursor, rowTwo, 11f, 500)
                    } else {
                        drawText(canvas, key.uppercase(Locale.ROOT), cursor, rowTwo, 11f, difficultyColor(key), weight = 500)
                    }
                }
            filters.posterLevelRange(Game.CHUNITHM)?.let { range ->
                cursor += 20f
                cursor += drawText(canvas, appString(R.string.best50_export_filter_level), cursor, rowTwo, 9.5f, palette.secondary, weight = 500) + 8f
                drawText(canvas, range, cursor, rowTwo, 11f, palette.primary, weight = 500)
            }
        }

        // --- Sections ------------------------------------------------------------------------

        private fun sectionRating(section: PosterSection) = if (ongeki)
            fixed(poster.contributions[when (section) { newSection -> 1; oldSection -> 0; else -> 2 }], 3)
        else fixed(ChuniPosterStats.sectionAverage(section.entries, section.slotCount), 2)

        private fun drawSection(canvas: Canvas, section: PosterSection, top: Float) {
            val baseline = top + 35f
            val captionBaseline = top + 48f

            // The accent bar and the count pill both hug the ink box of "27 px value +
            // 8 px caption", exactly like the prototype (~33 px tall).
            val groupTop = baseline - inkAscent("0123456789", 27f, 700)
            val groupBottom = captionBaseline + inkDescent("NEW RATING", 8f, 500)
            val groupHeight = groupBottom - groupTop
            val groupCenter = (groupTop + groupBottom) / 2f
            fillRoundRect(canvas, PADDING, groupTop, 4f, groupHeight, 2f, section.accent)

            val titleWidth = measure(section.title, 30f, 700)
            drawText(canvas, section.title, 60f, groupCenter + inkMid(section.title, 30f, 700), 30f, palette.primary, weight = 700)
            val badgeWidth = max(54f, measure(section.badge, 16f, 700) + 20f)
            val badgeLeft = 60f + titleWidth + 15f
            fillRoundRect(canvas, badgeLeft, groupTop, badgeWidth, groupHeight, 7f, withAlpha(section.accent, 0.086f))
            drawText(
                canvas,
                section.badge,
                badgeLeft + badgeWidth / 2f,
                groupCenter + inkMid(section.badge, 16f, 700),
                16f,
                section.accent,
                weight = 700,
                align = Paint.Align.CENTER,
            )

            ChuniPosterStats.sectionMetrics(section.entries)?.let { metrics ->
                // Two metrics + the section Rating share a uniform 136 px grid.
                drawText(canvas, fixed(metrics.averageConstant, 2), 1144f, baseline, 15f, palette.secondary, weight = 600, align = Paint.Align.RIGHT)
                drawText(canvas, "AVG. CONSTANT", 1144f, captionBaseline, 7.5f, palette.secondary, weight = 500, align = Paint.Align.RIGHT, tracking = 0.8f)
                val ps = section.entries.first().isPlatinum
                drawText(canvas, if (ps) fixed(poster.platinumAveragePercent, 2) + "%" else formatGrouped(metrics.averageScore), 1280f, baseline, 15f, palette.secondary, weight = 600, align = Paint.Align.RIGHT)
                drawText(canvas, if (ps) "AVG. PLATINUM" else "AVG. SCORE", 1280f, captionBaseline, 7.5f, palette.secondary, weight = 500, align = Paint.Align.RIGHT, tracking = 0.8f)
            }

            drawText(canvas, sectionRating(section), RIGHT_EDGE, baseline, 27f, palette.primary, weight = 700, align = Paint.Align.RIGHT, tracking = -0.5f)
            drawText(canvas, section.caption, RIGHT_EDGE - 1f, captionBaseline, 8f, palette.secondary, weight = 500, align = Paint.Align.RIGHT, tracking = 1.4f)

            section.entries.forEachIndexed { index, entry ->
                drawCard(canvas, entry, cardLeft(index), cardTop(top, index))
            }
        }

        private fun drawCard(canvas: Canvas, entry: BestPosterEntry, left: Float, top: Float) {
            val difficulty = entry.difficulty.lowercase(Locale.ROOT)
            val accent = difficultyColor(difficulty)

            // Cards are flat: the export-size shadow was invisible but cost a blurred redraw.
            fillRoundRect(canvas, left, top, CARD_WIDTH, CARD_HEIGHT, 12f, palette.card)
            strokeRoundRect(canvas, left, top, CARD_WIDTH, CARD_HEIGHT, 12f, palette.line)

            if (difficulty == "ultima") {
                fillRoundRect(canvas, left, top + 14f, 3f, JACKET_SIZE, 1.5f, stripeShader(left, top + 14f, 3f, JACKET_SIZE))
            } else {
                fillRoundRect(canvas, left, top + 14f, 3f, JACKET_SIZE, 1.5f, accent)
            }
            drawJacket(canvas, entry, left + 11f, top + 14f)

            val textLeft = left + 102f
            drawText(canvas, entry.title, textLeft, top + 24f, 12f, palette.primary, weight = 650, maxWidth = CARD_WIDTH - 112f)
            val score = if (entry.isPlatinum) "${entry.platinumScore} / ${entry.platinumMaximum}" else formatGrouped(entry.score)
            drawText(canvas, score, textLeft, top + 49f, if (entry.isPlatinum) 17f else 20f, palette.primary, weight = 750, tracking = -0.65f)

            // 定数 → chart Rating, the same grammar as maimaid's "14.2 → 319".
            val constantWidth = drawConstantBadge(canvas, entry, difficulty, accent, textLeft, top + 70f)
            val centreY = top + 67f
            drawText(canvas, "→", textLeft + constantWidth + 7f, centreY + inkMid("→", 13f, 800), 13f, palette.primary, weight = 800)
            val ratingText = fixed(entry.rating, if (ongeki) 3 else 2)
            drawText(canvas, ratingText, textLeft + constantWidth + 26f, centreY + inkMid(ratingText, 14f, 750), 14f, palette.primary, weight = 750)

            drawCardBadges(canvas, entry, textLeft, top + 90f)
        }

        private fun drawJacket(canvas: Canvas, entry: BestPosterEntry, left: Float, top: Float) {
            val destination = RectF(left, top, left + JACKET_SIZE, top + JACKET_SIZE)
            val jacket = entry.jacketPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
            canvas.withClip(Path().apply { addRoundRect(destination, 7f, 7f, Path.Direction.CW) }) {
                paint.style = Paint.Style.FILL
                paint.shader = null
                if (jacket == null) {
                    paint.color = palette.wash
                    drawRect(destination, paint)
                    drawText(this, "♪", left + JACKET_SIZE / 2f, top + 49f, 26f, palette.subtle, weight = 400, align = Paint.Align.CENTER)
                } else {
                    paint.isFilterBitmap = true
                    drawBitmap(jacket, centerCropSource(jacket.width, jacket.height), destination, paint)
                    jacket.recycle()
                }
                // Rank ribbon along the bottom edge; the rank is derived from the score so a
                // stale stored rank can never reach the poster.
                paint.color = palette.jacketOverlay
                drawRect(left, top + JACKET_SIZE - 20f, left + JACKET_SIZE, top + JACKET_SIZE, paint)
                val rank = entry.ribbon
                if (entry.isPlatinum && entry.platinumLevel == 6) {
                    val x = left + JACKET_SIZE / 2f
                    val y = top + JACKET_SIZE - 6f
                    drawText(this, "5", x - 1f, y, 12f, palette.rankOnJacket, weight = 800, align = Paint.Align.RIGHT)
                    applyText(12f, Color.WHITE, 800)
                    paint.shader = LinearGradient(x, y - 10f, x + 9f, y,
                        intArrayOf(0xFFFF598F.toInt(), 0xFFFFDA61.toInt(), 0xFF60FAD2.toInt(), 0xFFB595FF.toInt()),
                        null, Shader.TileMode.CLAMP)
                    drawText("★", x, y, paint)
                    paint.shader = null
                    return@withClip
                }
                val rankColor = if (rank == "SSS+" || rank == "5★") palette.rankOnJacket else palette.rankOnJacketSoft
                drawText(this, rank, left + JACKET_SIZE / 2f, top + JACKET_SIZE - 6f, 12f, rankColor, weight = 800, align = Paint.Align.CENTER, tracking = 0.7f)
            }
        }

        /** 定数 pill: pastel tint for most difficulties, striped plate for ULTIMA. */
        private fun drawConstantBadge(canvas: Canvas, entry: BestPosterEntry, difficulty: String, accent: Int, left: Float, baseline: Float): Float {
            val text = fixed(entry.constant, 1)
            val width = measure(text, 8f, 700) + 10f
            if (difficulty == "ultima") {
                fillRoundRect(canvas, left, baseline - 10f, width, 14f, 3f, stripeShader(left, baseline - 10f, width, 14f))
                drawText(canvas, text, left + 5f, baseline, 8f, Color.WHITE, weight = 700)
            } else {
                fillRoundRect(canvas, left, baseline - 10f, width, 14f, 3f, withAlpha(accent, 0.106f))
                drawText(canvas, text, left + 5f, baseline, 8f, accent, weight = 700)
            }
            return width
        }

        private fun drawCardBadges(canvas: Canvas, entry: BestPosterEntry, left: Float, baseline: Float) {
            var cursor = left
            if (entry.isPlatinum) {
                val label = fixed(entry.platinumPercent, 2) + "%"
                drawBadge(canvas, label, left, baseline, 0xFF3296A5.toInt(), 0x1938A9BA)
                return
            }
            // Badge order: CLEAR lamp → FULL COMBO → FULL CHAIN.
            entry.play.clear?.let { lamp ->
                val (foreground, background) = lampTone(lamp) ?: return@let
                cursor += drawBadge(canvas, lamp, cursor, baseline, foreground, withAlpha(background, 0.094f)) + 4f
            }
            entry.play.combo?.let { combo ->
                val (foreground, background) = comboTone(combo) ?: return@let
                cursor += drawBadge(canvas, combo, cursor, baseline, foreground, withAlpha(background, 0.094f)) + 4f
            }
            entry.play.sync?.let { chain ->
                // The chain mark is the least important badge, so it stays an outlined pill.
                drawOutlineBadge(canvas, gameLabel(chain), cursor, baseline, (chainTone(chain) ?: return@let).first)
            }
        }

        private fun drawBadge(canvas: Canvas, text: String, left: Float, baseline: Float, foreground: Int, background: Int): Float {
            val width = measure(text, 8f, 700) + 10f
            fillRoundRect(canvas, left, baseline - 10f, width, 14f, 3f, background)
            drawText(canvas, text, left + 5f, baseline, 8f, foreground, weight = 700)
            return width
        }

        private fun drawOutlineBadge(canvas: Canvas, text: String, left: Float, baseline: Float, color: Int): Float {
            val width = measure(text, 8f, 700) + 10f
            strokeRoundRect(canvas, left + 0.5f, baseline - 9.5f, width - 1f, 13f, 3f, withAlpha(color, 0.42f))
            drawText(canvas, text, left + 5f, baseline, 8f, color, weight = 700)
            return width
        }

        // --- Empty state and footer -----------------------------------------------------------

        private fun drawEmptyState(canvas: Canvas) {
            drawText(canvas, appString(R.string.text_no_scores_available), LOGICAL_WIDTH / 2f, sectionsTop + 90f, 25f, palette.secondary, weight = 600, align = Paint.Align.CENTER)
            drawText(
                canvas,
                appString(if (ongeki) R.string.best110_empty_hint else R.string.text_import_or_enter_scores_before_exporting_best),
                LOGICAL_WIDTH / 2f,
                sectionsTop + 128f,
                14f,
                palette.secondary,
                align = Paint.Align.CENTER,
                maxWidth = LOGICAL_WIDTH - 88f,
            )
        }

        private fun drawFooter(canvas: Canvas) {
            val top = height - 78f
            strokeLine(canvas, PADDING, top, RIGHT_EDGE, top, palette.line)
            drawText(canvas, CREDIT, PADDING, top + 35f, 12f, palette.accent, weight = 600, tracking = 0.3f)
            drawText(canvas, "DESIGNED BY SHIKOCHIN", PADDING, top + 53f, 7.5f, palette.secondary, weight = 500, tracking = 2f)
            drawText(canvas, versionLine, RIGHT_EDGE, top + 34f, 9f, palette.secondary, weight = 400, align = Paint.Align.RIGHT, maxWidth = 700f)
            drawText(canvas, dateLabel, RIGHT_EDGE, top + 52f, 8f, palette.subtle, weight = 400, align = Paint.Align.RIGHT, tracking = 0.8f)
        }

        // --- Derived values --------------------------------------------------------------------

        private fun posterHeight(): Int {
            val body = if (sections.isEmpty()) {
                EMPTY_STATE_HEIGHT
            } else {
                sections.fold(0f) { sum, section -> sum + sectionHeight(section.entries.size) }
            }
            return (sectionsTop + body + FOOTER_HEIGHT).roundToInt()
        }

        private fun drawStripedText(canvas: Canvas, value: String, x: Float, baseline: Float, size: Float, weight: Int): Float {
            applyText(size, Color.WHITE, weight)
            val width = paint.measureText(value)
            paint.shader = LinearGradient(x, 0f, x + max(width, 1f), 0f, ULTIMA_COLORS, ULTIMA_POSITIONS, Shader.TileMode.CLAMP)
            canvas.drawText(value, x, baseline, paint)
            paint.shader = null
            return width
        }

        // --- Shapes and paints ----------------------------------------------------------------

        private fun fillRoundRect(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, color: Int) {
            fillRoundRect(canvas, RectF(left, top, left + width, top + height), color, radius)
        }

        private fun fillRoundRect(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, shader: Shader) {
            paint.style = Paint.Style.FILL
            paint.shader = shader
            canvas.drawRoundRect(RectF(left, top, left + width, top + height), radius, radius, paint)
            paint.shader = null
        }

        private fun strokeRoundRect(canvas: Canvas, left: Float, top: Float, width: Float, height: Float, radius: Float, color: Int, strokeWidth: Float = 0.8f) {
            paint.style = Paint.Style.STROKE
            paint.shader = null
            paint.color = color
            paint.strokeWidth = strokeWidth
            canvas.drawRoundRect(RectF(left, top, left + width, top + height), radius, radius, paint)
            paint.style = Paint.Style.FILL
        }

        /** Repeated black/crimson bands, built like the app's repeated ULTIMA linear gradient. */
        private fun stripeShader(x: Float, y: Float, width: Float, height: Float): Shader =
            LinearGradient(x, y + height, x + max(width, height), y, ULTIMA_COLORS, ULTIMA_POSITIONS, Shader.TileMode.CLAMP)

        // --- Palette and formatting -----------------------------------------------------------

        private data class PosterSection(
            val title: String,
            val badge: String,
            val caption: String,
            val entries: List<BestPosterEntry>,
            val slotCount: Int,
            val accent: Int,
        )

        private data class LegendItem(val text: String, val color: Int, val offset: Float, val row: Int)

        private fun formatGrouped(value: Double): String = String.format(Locale.ROOT, "%,d", value.roundToInt())

        private fun fixed(value: Double, decimals: Int): String = String.format(Locale.ROOT, "%.${decimals}f", value)

        private fun difficultyOrder(value: String): Int = DIFFICULTY_ORDER.indexOf(value)

        private fun difficultyColor(value: String): Int = DIFFICULTY_COLORS[value] ?: DIFFICULTY_COLORS.getValue("master")

        private fun lampTone(type: String): Pair<Int, Int>? = when (type) {
            "CATASTROPHY" -> 0xFFA97CC4.toInt() to 0xFFB48CCB.toInt()
            "ABSOLUTE" -> 0xFF7F9BC9.toInt() to 0xFF87A3CF.toInt()
            "BRAVE" -> 0xFF7FA87F.toInt() to 0xFF87AF87.toInt()
            "HARD" -> 0xFFBD9455.toInt() to 0xFFC39A63.toInt()
            "CLEAR" -> 0xFF86B2C0.toInt() to 0xFF8CB6C3.toInt()
            "FAILED" -> 0xFFC98A86.toInt() to 0xFFC9938F.toInt()
            else -> null
        }

        /** AJC orange → AJ gold → FC green, the strength order CHUNITHM players read. */
        private fun comboTone(type: String): Pair<Int, Int>? = when (type) {
            "AB+", "AJC" -> 0xFFC2682F.toInt() to 0xFFCA763C.toInt()
            "AB", "AJ" -> 0xFFB89B3C.toInt() to 0xFFC0A44E.toInt()
            "FC" -> 0xFF6FA578.toInt() to 0xFF7CAB84.toInt()
            else -> null
        }

        private fun chainTone(type: String): Pair<Int, Int>? = when (type) {
            "FB" -> 0xFF659FBB.toInt() to 0xFF659FBB.toInt()
            "彩 FC" -> 0xFFAA78CC.toInt() to 0xFFB98AD7.toInt()
            "铂 FC" -> 0xFF93A3B6.toInt() to 0xFFA3B2C4.toInt()
            "金 FC" -> 0xFFB09155.toInt() to 0xFFBDA569.toInt()
            else -> null
        }
    }

    // --- Canvas geometry (DESIGN.md §2) ------------------------------------------------------

    private const val LOGICAL_WIDTH = CANVAS_WIDTH * 1f
    private const val RIGHT_EDGE = LOGICAL_WIDTH - PADDING
    private const val JACKET_SIZE = 80f
    private const val AVATAR_TARGET_PX = 256
    private const val HEADER_CONTENT_HEIGHT = 220f
    private const val FILTER_TOP = 228f
    private const val HEADER_HEIGHT = 292f
    private const val SECTION_GAP = 24f
    private const val EMPTY_STATE_HEIGHT = 240f
    /** Axis shared by the N/B pills and the two distribution bars: (165 + 228) / 2. */
    private const val ROW_CENTRE = (165f + FILTER_TOP) / 2f
    private const val DISTRIBUTION_WIDTH = 415f
    private const val LABEL_BASELINE = 180f
    private const val BAR_TOP = 187f
    private const val BAR_HEIGHT = 8f

    // --- Palette (DESIGN.md §5) --------------------------------------------------------------

    /** Rose = the current version ("new"), green = everything older. */
    private const val NEW_ACCENT = 0xFFCB907D.toInt()
    private const val OLD_ACCENT = 0xFF75A18E.toInt()

    private const val BLACK = 0xFF09090C.toInt()
    private const val RED = 0xFFE32655.toInt()
    private val ULTIMA_COLORS = intArrayOf(BLACK, BLACK, RED, RED, BLACK, BLACK, RED)
    private val ULTIMA_POSITIONS = floatArrayOf(0f, .2f, .43f, .55f, .64f, .83f, 1f)

    private val DIFFICULTY_ORDER = listOf("basic", "advanced", "expert", "master", "ultima")

    /** The poster uses maimaid's muted difficulty scale, not the app's saturated one. */
    private val DIFFICULTY_COLORS = mapOf(
        "basic" to 0xFF4EAE79.toInt(),
        "advanced" to 0xFFE2A142.toInt(),
        "expert" to 0xFFE27782.toInt(),
        "master" to 0xFF9D7BCC.toInt(),
        "lunatic" to 0xFFCF5185.toInt(),
        "ultima" to 0xFFBD4B62.toInt(),
    )
}

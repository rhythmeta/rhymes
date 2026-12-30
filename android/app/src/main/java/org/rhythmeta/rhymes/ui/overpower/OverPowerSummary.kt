package org.rhythmeta.rhymes.ui.overpower

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.Symbol
import ui.feice.mochi.basic.*
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun OverPowerSummaryCard(
    points: OverPowerPoints,
    coverageLabel: String,
    recordedCount: Int,
    totalCount: Int,
) {
    MochiSurface(Modifier.fillMaxWidth(), shape = MochiRoundedRectangle(18.dp),
        color = MochiDefaults.groupedContainer()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                RateRing(points)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SummaryMetric(appString(R.string.op_earned), overPowerNumber(points.earned))
                    SummaryMetric(appString(R.string.op_maximum), overPowerNumber(points.maximum))
                    SummaryMetric(coverageLabel, "$recordedCount / $totalCount")
                }
            }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(MochiTheme.colorScheme.onSurface.copy(alpha = .08f)))
            Text(nextGoal(points), style = MochiTheme.textStyles.subhead)
        }
    }
}

@Composable
internal fun OverPowerLevelSummaryCard(group: OverPowerLevel, scopeName: String) {
    val points = group.points
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    val track = colors.onSurface.copy(alpha = .10f)
    val fraction = (points.percent / 100).toFloat().coerceIn(0f, 1f)
    val minMetricWidth = with(LocalDensity.current) { 128.sp.toDp() }
    MochiSurface(Modifier.fillMaxWidth(), shape = MochiRoundedRectangle(18.dp),
        color = MochiDefaults.groupedContainer()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(scopeName, style = type.footnote.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(end = 12.dp).background(track, MochiCapsule)
                        .padding(horizontal = 10.dp, vertical = 5.dp))
                Text("${appString(R.string.op_chart_count)} ${group.recordedCount} / ${group.charts.size}",
                    style = type.subhead, color = colors.onSurfaceVariant)
            }
            Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                    Text(overPowerPercent(points.percent),
                        style = type.navTitle.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold))
                    Text(appString(R.string.op_rate), style = type.subhead, color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp))
                }
                Box(Modifier.fillMaxWidth().height(7.dp).background(track, MochiCapsule)) {
                    Spacer(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                        .background(overPowerTierBrush(points.tier), MochiCapsule))
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val metric = Modifier.weight(1f).widthIn(min = minMetricWidth)
                SummaryMetric(appString(R.string.op_earned), overPowerNumber(points.earned), metric)
                SummaryMetric(appString(R.string.op_maximum), overPowerNumber(points.maximum), metric)
            }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.onSurface.copy(alpha = .08f)))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Symbol(if (points.pointsToNext > 0) "target" else "circle-check", colors.onSurfaceVariant, 16)
                Text(nextGoal(points), style = type.subhead, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun RateRing(points: OverPowerPoints) {
    val ringSize = with(LocalDensity.current) { 126.sp.toDp() }
    val track = MochiTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val fill = overPowerTierBrush(points.tier)
    Box(Modifier.size(ringSize).semantics(mergeDescendants = true) {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = Stroke(width = 7.dp.toPx())
            val diameter = size.minDimension - stroke.width
            val bounds = Offset(center.x - diameter / 2, center.y - diameter / 2)
            drawCircle(track, radius = diameter / 2, style = stroke)
            drawArc(
                brush = fill, startAngle = -90f, sweepAngle = (points.percent * 3.6).toFloat(),
                useCenter = false, topLeft = bounds, size = Size(diameter, diameter), style = stroke,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(appString(R.string.op_rate), style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
            Text(overPowerPercent(points.percent), style = MochiTheme.textStyles.navTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.SemiBold))
    }
}

private fun nextGoal(points: OverPowerPoints): String {
    if (points.pointsToNext == 0.0) return appString(R.string.op_complete)
    val gap = overPowerNumber(points.pointsToNext)
    val tier = when (points.nextTier) {
        OverPowerTier.Silver -> appString(R.string.op_silver)
        OverPowerTier.Gold -> appString(R.string.op_gold)
        OverPowerTier.Platinum -> appString(R.string.op_platinum)
        OverPowerTier.Rainbow -> appString(R.string.op_rainbow)
        OverPowerTier.White, null -> return appString(R.string.op_gap, gap)
    }
    return appString(R.string.op_goal, tier, overPowerPercent(points.nextPercent.toDouble()), gap)
}
@Composable
internal fun overPowerTierBrush(tier: OverPowerTier): Brush = when (tier) {
    OverPowerTier.White -> SolidColor(MochiTheme.colorScheme.onSurface)
    OverPowerTier.Silver -> SolidColor(Color(0xFF8493A2))
    OverPowerTier.Gold -> SolidColor(Color(0xFFBA8829))
    OverPowerTier.Platinum -> SolidColor(Color(0xFF799BAF))
    OverPowerTier.Rainbow -> Brush.horizontalGradient(listOf(
        Color(0xFFE46670), Color(0xFFD2A13A), Color(0xFF479F89), Color(0xFF706ECB),
    ))
}

internal fun overPowerPercent(value: Double) = String.format(Locale.ROOT, "%.2f%%", value)
internal fun overPowerNumber(value: Double): String = String.format(Locale.ROOT, "%,.3f", value).removeSuffix("0")

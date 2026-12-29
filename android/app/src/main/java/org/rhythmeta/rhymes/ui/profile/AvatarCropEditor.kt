package org.rhythmeta.rhymes.ui.profile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.launch
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import ui.feice.mochi.basic.*
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun AvatarCropEditor(
    bitmap: Bitmap,
    onDismiss: () -> Unit,
    onApply: (Bitmap) -> Unit,
) {
    val sheet = rememberMochiSheetState(detents = listOf(MochiSheetDetent.Large))
    LaunchedEffect(sheet) { sheet.show() }
    // The parent glass sheet supplies a transparent sheet background to its children.
    val colors = MochiTheme.colorScheme
    val background = if (colors.isDark) colors.surfaceContainerLow else colors.surfaceContainer
    MochiMaterialsScope(MochiMaterials()) {
        MochiSheet(state = sheet, color = background, onDismiss = onDismiss, grabber = false) {
            ProfileSheetLayout(title = appString(R.string.text_crop_avatar), cancel = { sheet.hide() }) {
                AvatarCropContent(
                    bitmap = bitmap,
                    onApply = {
                        onApply(it)
                        sheet.hide()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun AvatarCropContent(
    bitmap: Bitmap,
    onApply: (Bitmap) -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var rotation by remember(bitmap) { mutableFloatStateOf(0f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val transformState = rememberTransformableState { zoom, pan, rotationChange ->
        val diameter = canvasSize.width.toFloat().coerceAtLeast(1f)
        val base = baseSize(bitmap, diameter)
        scale = (scale * zoom).coerceIn(minScale(base, diameter), MaximumScale)
        offset = clampOffset(offset + pan, base, diameter, scale)
        rotation = (rotation + rotationChange) % 360f
    }
    LaunchedEffect(bitmap, canvasSize) {
        if (canvasSize.width > 0) {
            val diameter = canvasSize.width.toFloat().coerceAtLeast(1f)
            scale = minScale(baseSize(bitmap, diameter), diameter)
            offset = Offset.Zero
            rotation = 0f
        }
    }
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val cropSize = minOf(maxWidth, 420.dp)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = appString(R.string.text_drag_zoom_or_rotate_to_adjust_your),
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .size(cropSize)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .onSizeChanged { canvasSize = it }
                    .transformable(transformState),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val diameter = size.minDimension
                    val base = baseSize(bitmap, diameter)
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.withTranslation(
                            size.width / 2f + offset.x,
                            size.height / 2f + offset.y,
                        ) {
                            rotate(rotation)
                            scale(scale, scale)
                            drawBitmap(
                                bitmap,
                                null,
                                RectF(-base.x / 2f, -base.y / 2f, base.x / 2f, base.y / 2f),
                                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
                            )
                        }
                    }
                    drawCircle(
                        Color.White.copy(alpha = 0.85f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MochiButton(
                    style = MochiButtonStyle.Tonal,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            val diameter = canvasSize.width.toFloat()
                            if (diameter > 0f) {
                                scale = minScale(baseSize(bitmap, diameter), diameter)
                                offset = Offset.Zero
                                rotation = 0f
                            }
                        }
                    },
                ) { Text(appString(R.string.text_reset)) }
                MochiButton(
                    onClick = {
                        val diameter = canvasSize.width.toFloat()
                        if (diameter > 0f) {
                            onApply(
                                renderAvatar(
                                    bitmap,
                                    baseSize(bitmap, diameter),
                                    scale,
                                    rotation,
                                    offset,
                                    diameter,
                                ),
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(appString(R.string.text_use_avatar))
                }
            }
        }
    }
}

private fun baseSize(bitmap: Bitmap, diameter: Float): Offset {
    val ratio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
    return if (ratio >= 1f) Offset(diameter * ratio, diameter) else Offset(diameter, diameter / ratio)
}

private fun minScale(base: Offset, diameter: Float): Float = (diameter / min(base.x, base.y)).coerceAtLeast(1f)

private fun clampOffset(value: Offset, base: Offset, diameter: Float, scale: Float): Offset {
    val x = max(base.x * scale / 2f - diameter / 2f, 0f)
    val y = max(base.y * scale / 2f - diameter / 2f, 0f)
    return Offset(value.x.coerceIn(-x, x), value.y.coerceIn(-y, y))
}

private fun renderAvatar(
    bitmap: Bitmap,
    base: Offset,
    scale: Float,
    rotation: Float,
    offset: Offset,
    diameter: Float,
): Bitmap {
    val output = createBitmap(AvatarExportSize, AvatarExportSize)
    val canvas = Canvas(output)
    val ratio = AvatarExportSize.toFloat() / diameter
    canvas.withTranslation(
        AvatarExportSize / 2f + offset.x * ratio,
        AvatarExportSize / 2f + offset.y * ratio,
    ) {
        rotate(rotation)
        scale(scale * ratio, scale * ratio)
        drawBitmap(
            bitmap,
            null,
            RectF(-base.x / 2f, -base.y / 2f, base.x / 2f, base.y / 2f),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
    }
    return output
}

private const val MaximumScale = 4f
private const val AvatarExportSize = 512

package org.rhythmeta.rhymes.ui.collectibles

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import java.io.DataInputStream
import java.io.FileInputStream
import java.util.zip.GZIPInputStream
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.isActive
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import ui.feice.mochi.basic.MochiSegmentedControl

private class PartnerLayer(val image: Bitmap, val glow: Boolean, val alpha: Int, val matrix: Matrix)
private typealias Pose = Array<PartnerLayer>

internal class PartnerAnimation(path: String) {
    private val centerX: Float
    private val centerY: Float
    private val width: Float
    private val height: Float
    private val clips: Array<Array<Pose>>

    init {
        DataInputStream(GZIPInputStream(FileInputStream(path)).buffered()).use { input ->
            require(input.readInt() == 0x52485031)
            val left = input.readFloat()
            val bottom = input.readFloat()
            val right = input.readFloat()
            val top = input.readFloat()
            width = right - left
            height = top - bottom
            require(width > 0 && height > 0 && width.isFinite() && height.isFinite())
            centerX = (left + right) / 2
            centerY = -(bottom + top) / 2
            var pixels = 0L
            val images = Array(input.readUnsignedShort().also { require(it in 1..256) }) {
                val bytes = ByteArray(input.readInt().also { require(it in 1..4_000_000) })
                input.readFully(bytes)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                require(bounds.outWidth > 0 && bounds.outHeight > 0)
                pixels += bounds.outWidth.toLong() * bounds.outHeight
                require(pixels <= 16_000_000)
                requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            }
            var layers = 0
            clips = Array(6) {
                Array(input.readUnsignedShort().also { require(it in 1..1800) }) {
                    Array(input.readUnsignedShort().also { layers += it; require(layers <= 100_000) }) {
                        val slot = input.readUnsignedShort()
                        val alpha = input.readUnsignedByte()
                        val values = FloatArray(9)
                        for (i in 0..5) values[i] = input.readFloat().also { require(it.isFinite()) }
                        values[8] = 1f
                        PartnerLayer(images[slot and 0x7fff], slot and 0x8000 != 0, alpha,
                            Matrix().apply { setValues(values) })
                    }
                }
            }
            require(input.read() == -1)
        }
    }

    @Composable
    fun Display(onTap: () -> Unit, overlay: @Composable BoxScope.() -> Unit) {
        var selected by remember(this) { mutableIntStateOf(0) }
        var replay by remember(this) { mutableIntStateOf(0) }
        var pose by remember(this) { mutableStateOf(clips[0].first()) }
        val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
        LaunchedEffect(this, replay) {
            val sequence = when (selected) {
                1 -> listOf(1)
                2 -> listOf(2, 3, 3, 4)
                3 -> listOf(5)
                else -> emptyList()
            }
            val start = withFrameNanos { it }
            val duration = sequence.sumOf { clips[it].size }
            while (isActive) {
                val tick = withFrameNanos { ((it - start) * 30 / 1_000_000_000L).toInt() }
                if (tick >= duration) {
                    selected = 0
                    pose = clips[0][(tick - duration) % clips[0].size]
                } else {
                    var offset = tick
                    for (clip in sequence) {
                        if (offset < clips[clip].size) {
                            pose = clips[clip][offset]
                            break
                        }
                        offset -= clips[clip].size
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth()) {
            Canvas(Modifier.fillMaxWidth().height(312.dp).clickable(onClickLabel = appString(R.string.text_random_motion_and_voice)) {
                selected = (1..3).filterNot { it == selected }.random()
                replay++
                onTap()
            }) {
                val canvas = drawContext.canvas.nativeCanvas
                val scale = minOf(size.width / width, size.height / height)
                canvas.save()
                canvas.translate(size.width / 2, size.height / 2)
                canvas.scale(scale, scale)
                canvas.translate(-centerX, -centerY)
                for (layer in pose) {
                    paint.alpha = layer.alpha
                    paint.blendMode = if (layer.glow) BlendMode.SCREEN else BlendMode.SRC_OVER
                    canvas.drawBitmap(layer.image, layer.matrix, paint)
                }
                canvas.restore()
            }
            overlay()
        }
        MochiSegmentedControl(selected, { selected = it; replay++ },
            persistentListOf(appString(R.string.text_idle), appString(R.string.text_welcome), appString(R.string.text_happy), appString(R.string.text_sad)), Modifier.fillMaxWidth())
    }
}

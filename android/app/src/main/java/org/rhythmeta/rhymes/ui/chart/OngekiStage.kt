package org.rhythmeta.rhymes.ui.chart

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.preview.ongeki.OngekiRenderer
import org.rhythmeta.rhymes.preview.ongeki.OngekiArt
import androidx.compose.ui.Alignment
import kotlinx.coroutines.CancellationException
import android.util.Log

@Composable
internal fun OngekiStage(data: PreviewData.Ongeki, clock: PreviewPlayback, options: PreviewOptions,
                         profile: Profile, rating: Double, jacket: String?, plate: Bitmap?) {
    val settings = options.c
    val speed = options.ongekiSpeed
    val context = LocalContext.current
    val result by produceState<Result<OngekiRenderer>?>(null, data) {
        value = try {
            withContext(Dispatchers.Default) {
                val art = OngekiArt.load(context.assets)
                Result.success(OngekiRenderer(data, art))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("OngekiStage", "Cannot prepare chart", e)
            Result.failure(e)
        }
    }
    val renderer = result?.getOrNull()
    if (renderer != null) {
        Canvas(Modifier.fillMaxSize()) {
            val rate = options.speed * if (clock.boost) 1.5f else 1f
            drawIntoCanvas {
                renderer.draw(it.nativeCanvas, size.width, size.height, clock.position.toFloat(),
                    speed, settings.speedScale(rate), settings.mirror,
                    settings.showHitEffects, settings.showJudge, settings.judgePosition, options.stealthField)
            }
        }
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val message = result?.exceptionOrNull()?.message ?: "…"
            androidx.compose.foundation.text.BasicText(message, style = androidx.compose.ui.text.TextStyle(
                color = androidx.compose.ui.graphics.Color.White))
        }
    }
    val cover by produceState<Bitmap?>(null, jacket) {
        value = if (jacket == null) null else withContext(Dispatchers.IO) {
            val request = ImageRequest.Builder(context).data(jacket).size(256).allowHardware(false).build()
            context.imageLoader.execute(request).drawable?.toBitmap()
        }
    }
    val catalog = LocalCatalogs.current[Game.ONGEKI]
    val title = remember(catalog, profile.title) {
        catalog?.collectibles?.firstOrNull { it.kind == "title" && it.name == profile.title }
    }
    val avatar by produceState<Bitmap?>(null, profile.avatarFile) {
        value = profile.avatarFile?.let { AvatarFiles(context).read(it) }
    }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { canvas ->
            val c = canvas.nativeCanvas
            c.save()
            val hudHeight = 1080f / OngekiRenderer.ASPECT_RATIO
            c.scale(size.width / 1080f, size.height / hudHeight)
            fun box(x: Float, y: Float, w: Float, h: Float, color: Int) {
                paint.color = color
                c.drawRect(x,y,x+w,y+h,paint)
            }
            // ogPlate is a 1080 x 296 atlas. Preserve alpha in the bottom
            // strip and leave the top plate visible below the song panel.
            if (plate != null) {
                paint.color = Color.WHITE
                val split = plate.height * 168 / 296
                c.drawBitmap(plate, Rect(0,0,plate.width,split), RectF(0f,0f,1080f,168f), paint)
                c.drawBitmap(plate, Rect(0,split,plate.width,plate.height), RectF(0f,hudHeight-128f,1080f,hudHeight), paint)
            } else {
                box(0f,0f,1080f,154f,0xfff9f4df.toInt())
                box(0f,hudHeight-60f,1080f,60f,0xfff9f4df.toInt())
            }
            renderer?.header?.draw(c, profile.name, profile.title, title?.rare, avatar,
                clock.visuals.ongekiBattlePoint, cover, speed, settings.mirror)
            c.restore()
        }
    }
    if (renderer != null) {
        // The UI clock is independent of chart seeking, pausing and playback speed.
        var elapsed by remember(renderer) { mutableFloatStateOf(0f) }
        if (renderer.header.scrolls) LaunchedEffect(renderer) {
            val start = withFrameNanos { it }
            while (true) withFrameNanos { elapsed = (it - start) / 1_000_000_000f }
        }
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { canvas ->
                val c = canvas.nativeCanvas
                c.save()
                c.scale(size.width / 1080f, size.height * OngekiRenderer.ASPECT_RATIO / 1080f)
                renderer.header.drawSongText(c, elapsed)
                renderer.header.drawRating(c, rating, if (rating >= 20.0) clock.position else 0.0)
                c.restore()
            }
        }
    }
}

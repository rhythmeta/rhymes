package org.rhythmeta.rhymes.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.darkColorScheme
import ui.feice.mochi.theme.lightColorScheme

// model 是按游戏分目录的本地路径或完整资源 URL。只缓存色板，位图交给 Coil 管理。
private val schemes = LruCache<Pair<String, Boolean>, MochiColorScheme>(128)
private val paletteWorker = Dispatchers.Default.limitedParallelism(1)

internal fun cachedJacketScheme(model: String, dark: Boolean) = schemes.get(model to dark)

private fun prepareScheme(model: String, dark: Boolean, image: Bitmap): MochiColorScheme? {
    cachedJacketScheme(model, dark)?.let { return it }
    // 硬件图仅在后台取色时读取一次，显示始终使用原图。
    val source = if (image.config == Bitmap.Config.HARDWARE) {
        image.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else image
    val sample = Bitmap.createScaledBitmap(source, 96, 96, true)
    val pixels = IntArray(96 * 96)
    sample.getPixels(pixels, 0, 96, 0, 0, 96, 96)
    if (sample !== source) sample.recycle()
    if (source !== image) source.recycle()
    val seed = Color(JacketColors.average(pixels, 96, 96) or 0xff000000.toInt())
    val scheme = if (dark) darkColorScheme(seed, PaletteStyle.TonalSpot)
        else lightColorScheme(seed, PaletteStyle.TonalSpot)
    schemes.put(model to dark, scheme)
    return scheme
}

@Composable
internal fun JacketImage(
    model: String, description: String?, modifier: Modifier,
    colorFilter: ColorFilter? = null, alpha: Float = 1f,
    onScheme: ((MochiColorScheme) -> Unit)? = null,
) {
    val context = LocalContext.current
    val dark = MochiTheme.colorScheme.isDark
    // AsyncImage resolves list and grid thumbnails from their layout constraints.
    val detail = onScheme != null
    val request = remember(context, model, detail) {
        ImageRequest.Builder(context).data(model).allowHardware(true).apply {
            if (detail) size(768)
        }.build()
    }
    key(model, dark) {
        val scope = rememberCoroutineScope()
        AsyncImage(request, description, modifier, contentScale = ContentScale.Crop,
            colorFilter = colorFilter, alpha = alpha,
            onSuccess = { state ->
                val image = (state.result.drawable as? BitmapDrawable)?.bitmap ?: return@AsyncImage
                if (onScheme == null && cachedJacketScheme(model, dark) != null) return@AsyncImage
                scope.launch {
                    // 滚出屏幕即取消。详情直达或快速点击时不等待。
                    if (onScheme == null) delay(160)
                    val scheme = cachedJacketScheme(model, dark) ?: withContext(paletteWorker) {
                        prepareScheme(model, dark, image)
                    }
                    if (scheme != null) onScheme?.invoke(scheme)
                }
            })
    }
}

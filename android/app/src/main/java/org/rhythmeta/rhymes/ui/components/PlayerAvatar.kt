package org.rhythmeta.rhymes.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.ui.collectibles.CollectibleImages
import ui.feice.mochi.basic.MochiAvatar
import ui.feice.mochi.list.MochiListIconTile
import ui.feice.mochi.theme.MochiTheme

private val avatarCache = object : android.util.LruCache<String, Bitmap>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

internal class AvatarFiles(private val context: Context) {
    private val directory = File(context.filesDir, "profile-avatars")

    private fun file(name: String): File {
        require(name == File(name).name && name.endsWith(".png"))
        return File(directory, name)
    }

    private fun presetId(name: String) = MaiPresetAvatar.fromFile(name)?.takeIf { name == MaiPresetAvatar.reference(it) }

    suspend fun resolve(name: String): File? {
        val id = presetId(name) ?: return file(name)
        return try {
            CollectibleImages.resolve(context, MaiPresetAvatar.url(id))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun bytes(name: String): ByteArray? = if (presetId(name) == null) file(name).readBytes() else null

    fun stage(bytes: ByteArray, iconId: Int? = null): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096)
        directory.mkdirs()
        val prefix = iconId?.let { "icon-$it-" }.orEmpty()
        val target = file("$prefix${UUID.randomUUID()}.png")
        try {
            target.writeBytes(bytes)
            return target.name
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    suspend fun read(name: String): Bitmap? = withContext(Dispatchers.IO) {
        avatarCache.get(name) ?: resolve(name)?.let { BitmapFactory.decodeFile(it.path) }?.also { avatarCache.put(name, it) }
    }

    suspend fun decodePhoto(uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val size = info.size
            val scale = 3072f / maxOf(size.width, size.height)
            if (scale < 1f) decoder.setTargetSize(
                (size.width * scale).toInt().coerceAtLeast(1),
                (size.height * scale).toInt().coerceAtLeast(1),
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    suspend fun write(bitmap: Bitmap, iconId: Int? = null): String = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val prefix = iconId?.let { "icon-$it-" }.orEmpty()
        val target = file("$prefix${UUID.randomUUID()}.png")
        try {
            target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            target.name
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    suspend fun remove(name: String?) = withContext(Dispatchers.IO) {
        if (name != null && presetId(name) == null) {
            avatarCache.remove(name)
            file(name).delete()
        }
    }
}

@Composable
internal fun PlayerAvatar(name: String?, size: Dp, preview: Bitmap? = null) {
    val context = LocalContext.current
    key(name, preview) {
        val bitmap by produceState(preview ?: name?.let { avatarCache.get(it) }) {
            if (value == null && name != null) value = AvatarFiles(context).read(name)
        }
        val colors = MochiTheme.colorScheme
        MochiAvatar(size = size) {
            val image = bitmap
            if (image != null) {
                Image(image.asImageBitmap(), null, Modifier.fillMaxSize())
            } else {
                MochiListIconTile(colors.primaryContainer, size = size, cornerRadius = size / 2) {
                    Symbol("user-round", colors.onPrimaryContainer, (size.value * .52f).toInt())
                }
            }
        }
    }
}

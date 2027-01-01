package org.rhythmeta.rhymes.ui.collectibles

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString

/** Collectible art is permanent app data, independent of Coil eviction and catalog updates. */
internal object CollectibleImages {
    private val resource = Regex("""https://maimaid-assets\.rhythmeta\.org/collections/([a-z]+)/([0-9]+\.(?:png|webp))""")
    private val ongekiResource = Regex("""https://ongekid-assets\.rhythmeta\.org/collections/([a-zA-Z]+)/([0-9]+-[0-9a-f]{64}\.webp)""")
    private val chuniResource = Regex("""https://chusandump\.rhythmeta\.org/([a-zA-Z]+)/([a-zA-Z0-9_-]+\.(?:png|webp))""")
    private val locks = Array(64) { Mutex() }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun resolve(context: Context, url: String): File? {
        if (url == PREVIEW_PENGUIN_IMAGE) return withContext(Dispatchers.IO) {
            val file = context.noBackupFilesDir.resolve("collectible_images/chunithm/characters/114514.png")
            locks[url.hashCode() and locks.lastIndex].withLock {
                if (!file.validImage()) {
                    file.parentFile?.mkdirs()
                    context.assets.open(url.removePrefix("asset:///")).use { input ->
                        file.outputStream().use { input.copyTo(it) }
                    }
                }
                file
            }
        }
        val mai = resource.matchEntire(url)
        val ongeki = ongekiResource.matchEntire(url)
        val match = mai ?: ongeki ?: chuniResource.matchEntire(url) ?: return null
        val (kind, filename) = match.destructured
        val game = if (mai != null) "maimai" else if (ongeki != null) "ongeki" else "chunithm"
        if (kind !in (if (mai != null) collectibleKinds else if (ongeki != null) ongekiArtworkKinds else chuniCollectibleKinds)) return null
        return withContext(Dispatchers.IO) {
            val root = context.noBackupFilesDir.resolve("collectible_images/$game/$kind")
            val file = root.resolve(filename)
            locks[url.hashCode() and locks.lastIndex].withLock {
                if (file.validImage()) return@withLock file
                check(root.isDirectory || root.mkdirs() || root.isDirectory)
                val temp = root.resolve("$filename.download")
                try {
                    // Preserve artwork already downloaded by versions using Coil's disk cache.
                    val restored = try {
                        context.imageLoader.diskCache?.openSnapshot(url)?.use {
                            it.data.toFile().copyTo(temp, overwrite = true)
                            temp.validImage()
                        } == true
                    } catch (_: IOException) { false }
                    if (!restored) download(url, temp)
                    check(temp.renameTo(file)) { appString(R.string.text_could_not_save_collectible_image) }
                    file
                } finally {
                    temp.delete()
                }
            }
        }
    }

    private fun File.validImage(): Boolean {
        if (!isFile || length() == 0L) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    private fun download(url: String, temp: File) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("User-Agent", "rhymes")
            check(connection.responseCode == HttpURLConnection.HTTP_OK)
            val size = connection.contentLengthLong
            val written = connection.inputStream.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            check((size < 0 || size == written) && temp.validImage()) { appString(R.string.text_incomplete_collectible_image) }
        } finally {
            connection.disconnect()
        }
    }
}

// Keep only file references. Coil owns the bitmaps for both ends of the transition.
private val recentArtwork = LruCache<String, File>(128)

@Composable
internal fun CollectibleImage(url: String, label: String, modifier: Modifier, onLoaded: () -> Unit = {}, onError: () -> Unit) {
    val context = LocalContext.current.applicationContext
    key(url) {
        val latestError by rememberUpdatedState(onError)
        val local by produceState<File?>(recentArtwork.get(url), url) {
            if (value != null) return@produceState
            try {
                val file = requireNotNull(CollectibleImages.resolve(context, url))
                recentArtwork.put(url, file)
                value = file
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { latestError() }
        }
        val file = local
        if (file == null) {
            Spacer(modifier)
        } else {
            val request = remember(context, file) {
                val size = if (file.parentFile?.name in listOf("frame", "card", "ogPlate")) 1080 else 768
                ImageRequest.Builder(context).data(file).size(size).build()
            }
            AsyncImage(request, label, modifier, contentScale = ContentScale.Fit,
                onSuccess = { onLoaded() },
                onError = {
                    recentArtwork.remove(url)
                    latestError()
                })
        }
    }
}

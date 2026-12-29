package org.rhythmeta.rhymes.ui.collectibles

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.imageLoader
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
    private val locks = Array(64) { Mutex() }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun resolve(context: Context, url: String): File? {
        val match = resource.matchEntire(url) ?: return null
        val (kind, filename) = match.destructured
        if (kind !in collectibleKinds) return null
        return withContext(Dispatchers.IO) {
            val root = context.noBackupFilesDir.resolve("collectible_images/maimai/$kind")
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

@Composable
internal fun CollectibleImage(url: String, label: String, modifier: Modifier, onError: () -> Unit) {
    val context = LocalContext.current.applicationContext
    key(url) {
        val latestError by rememberUpdatedState(onError)
        val local by produceState<File?>(null, url) {
            try {
                value = requireNotNull(CollectibleImages.resolve(context, url))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { latestError() }
        }
        AsyncImage(local, label, modifier, contentScale = ContentScale.Fit,
            onError = { if (local != null) latestError() })
    }
}

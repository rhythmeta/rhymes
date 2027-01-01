package org.rhythmeta.rhymes.ui.song

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.collectibles.CollectibleImages
import org.rhythmeta.rhymes.ui.components.Symbol
import ui.feice.mochi.basic.MochiItem

@Composable
internal fun jacketMenuItems(model: String?, title: String, showMessage: (String) -> Unit): List<MochiItem> {
    val context = LocalContext.current
    return imageMenuItems(title, { jacketFile(context, model, title) }, showMessage)
}

@Composable
internal fun imageMenuItems(title: String, source: suspend () -> File?, showMessage: (String) -> Unit): List<MochiItem> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return listOf(
        MochiItem(label = appString(R.string.text_copy), icon = { Symbol("copy", it) }, onClick = {
            scope.launch {
                showMessage(if (copyJacket(context, source(), title)) appString(R.string.text_copied) else appString(R.string.text_copy_failed))
            }
        }),
        MochiItem(label = appString(R.string.text_save), icon = { Symbol("download", it) }, onClick = {
            scope.launch {
                showMessage(if (saveJacket(context, source())) appString(R.string.text_saved_to_downloads) else appString(R.string.text_could_not_save))
            }
        }),
        MochiItem(label = appString(R.string.text_share), icon = { Symbol("share", it) }, onClick = {
            scope.launch {
                if (!shareJacket(context, source(), title)) showMessage(appString(R.string.text_could_not_share))
            }
        }),
    )
}

private suspend fun copyJacket(context: Context, file: File?, title: String): Boolean {
    val uri = jacketUri(context, file) ?: return false
    return runCatching {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        withContext(Dispatchers.Main.immediate) {
            clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, title, uri))
        }
        true
    }.getOrDefault(false)
}

private suspend fun saveJacket(context: Context, file: File?): Boolean {
    val source = file ?: return false
    return withContext(Dispatchers.IO) { saveJacketToDownloads(context, source) }
}

private suspend fun shareJacket(context: Context, file: File?, title: String): Boolean {
    val uri = jacketUri(context, file) ?: return false
    return runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = context.contentResolver.getType(uri) ?: "image/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        withContext(Dispatchers.Main.immediate) {
            context.startActivity(Intent.createChooser(send, appString(R.string.text_share_cover)))
        }
        true
    }.getOrDefault(false)
}

private fun jacketUri(context: Context, file: File?): Uri? {
    if (file == null) return null
    return runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()
}

private suspend fun jacketFile(context: Context, model: String?, title: String): File? = withContext(Dispatchers.IO) {
    if (model.isNullOrBlank()) return@withContext null
    runCatching {
        val directory = File(context.cacheDir, "shared_jackets").apply { mkdirs() }
        val base = File(model.substringBefore('?'))
        val extension = base.extension.lowercase().takeIf { it in JacketExtensions } ?: "png"
        val safeTitle = title.trim()
            .replace(InvalidFileNameCharacters, "_")
            .trim('.', ' ')
            .take(80)
            .ifEmpty { "rhymes-cover" }
        val destination = File(directory, "$safeTitle.$extension")
        val local = CollectibleImages.resolve(context, model) ?: File(model)
        if (local.isFile) {
            local.copyTo(destination, overwrite = true)
        } else {
            val connection = URL(model).openConnection().apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "rhymes")
            }
            connection.getInputStream().use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
        }
        destination.takeIf { it.length() > 0 }
    }.getOrNull()
}

private fun saveJacketToDownloads(context: Context, source: File): Boolean {
    val resolver = context.contentResolver
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(source.extension.lowercase()) ?: "image/*"
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, source.name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/rhymes")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
    return runCatching {
        resolver.openOutputStream(uri)?.use { output ->
            source.inputStream().use { input -> input.copyTo(output) }
        } ?: error("Unable to open download destination")
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
            null,
            null,
        )
        true
    }.getOrElse {
        resolver.delete(uri, null, null)
        false
    }
}

private val InvalidFileNameCharacters = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
private val JacketExtensions = setOf("jpg", "jpeg", "png", "webp")

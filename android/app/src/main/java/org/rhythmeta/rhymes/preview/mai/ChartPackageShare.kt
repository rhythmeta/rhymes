package org.rhythmeta.rhymes.preview.mai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.BufferedOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.PreviewData
import org.rhythmeta.rhymes.ChartPreviews
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands the cached chart package to the system share sheet. The activity does the destination
 * picking, so the preview no longer asks for a storage location up front.
 */
internal fun shareChartPackage(
    context: Context,
    file: File,
    format: ChartPackageFormat,
    chooserTitle: String,
) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = format.mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        // Clip data (not just EXTRA_STREAM) grants the read permission to every chooser target.
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(sendIntent, chooserTitle))
}

internal suspend fun packageChart(context: Context, repository: ChartPreviews, data: PreviewData.Mai, title: String, difficulty: String,
                                  jacket: String?, format: ChartPackageFormat): File = withContext(Dispatchers.IO) {
    val audioFile = data.asset?.let { asset ->
        ChartTrackCache.ensure(context, asset, repository)
    }
    val directory = File(context.cacheDir, "shared_charts").apply { mkdirs() }
    directory.listFiles()?.forEach { it.delete() }
    val destination = File(directory, chartPackageFileName(title, difficulty, format))
    ZipOutputStream(BufferedOutputStream(destination.outputStream())).use { zip ->
        zip.putNextEntry(ZipEntry("maidata.txt"))
        zip.write(data.maidata.encodeToByteArray())
        zip.closeEntry()
        if (audioFile != null) {
            zip.putNextEntry(ZipEntry("track.mp3"))
            audioFile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        val cover = audioFile?.let(Mp3CoverArt::read) ?: jacket?.let { File(it).takeIf(File::isFile)?.readBytes() }
        if (cover != null) writePngEntry(zip, "bg.png", cover)
    }
    destination
}
private fun chartPackageFileName(
    title: String?,
    difficulty: String?,
    format: ChartPackageFormat,
): String {
    val base = listOfNotNull(
        title?.trim()?.takeIf { it.isNotEmpty() },
        difficulty?.trim()?.takeIf { it.isNotEmpty() },
    ).joinToString(" - ").ifEmpty { "chart" }
    val sanitized = base.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    return "${sanitized.take(120)}.${format.fileSuffix}"
}

private fun writePngEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
    zip.putNextEntry(ZipEntry(name))
    if (isPng(bytes)) {
        zip.write(bytes)
    } else {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        if (bitmap != null) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, zip)
            bitmap.recycle()
        }
    }
    zip.closeEntry()
}

private fun isPng(bytes: ByteArray): Boolean =
    bytes.size > 8 &&
        bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
        bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()


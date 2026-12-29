package org.rhythmeta.rhymes.core.diagnostics

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import androidx.core.content.FileProvider
import java.io.File
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString

internal suspend fun shareDiagnosticLog(context: Context) {
    val uri = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "diagnostics").apply { mkdirs() }
        val now = System.currentTimeMillis()
        directory.listFiles()?.filter { now - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
        val file = File(directory, "rhymes-log-$now.txt")
        file.bufferedWriter().use { out ->
            out.appendLine("rhymes ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            out.appendLine("Generated: ${Instant.now()}")
            out.appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            out.appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            out.appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
            out.appendLine("\n== Current process warnings and errors ==")
            val process = ProcessBuilder("/system/bin/logcat", "-d", "-v", "threadtime",
                "--pid=${Process.myPid()}", "-t", "2000", "*:W").start()
            try {
                var count = 0
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.filterNot { it.startsWith("---------") }.forEach { line ->
                        out.appendLine(redactLogLine(line))
                        count++
                    }
                }
                check(process.waitFor() == 0)
                if (count == 0) out.appendLine("No recent warnings or errors.")
            } finally {
                process.destroy()
            }
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(appString(R.string.text_rhymes_logs), uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, appString(R.string.text_send_logs)))
}

private val sensitiveField = Regex(
    """(?i)\b(authorization|cookie|password|(?:access[_-]?|refresh[_-]?)?token|secret|session[_-]?id|api[_-]?key|authcode|openid|user[_-]?id|qr[_-]?code)["']?\s*[:=]|\bbearer\s+"""
)
private val privateValue = Regex("""(?i)(?:https?|rhymes)://\S+|[\w.+-]+@[\w.-]+|\b[A-Za-z0-9_-]{24,}\b|\b\d{10,}\b""")

private fun redactLogLine(line: String): String {
    if (sensitiveField.containsMatchIn(line)) return "[Sensitive line removed]"
    return privateValue.replace(line, "[redacted]")
}

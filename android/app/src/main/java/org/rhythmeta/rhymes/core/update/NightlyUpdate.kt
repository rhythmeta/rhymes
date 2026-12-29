package org.rhythmeta.rhymes.core.update

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.rhythmeta.rhymes.*

private const val UPDATE_PROXY = "https://gh-proxy.com"

internal data class UpdateCommit(val sha: String, val title: String)

internal data class NightlyUpdate(
    val code: Int, val name: String, val runId: Long, val bytes: Long, val sha256: String,
    val apkId: Long, val commit: String, val author: String, val builtAt: Long,
    val changes: List<UpdateCommit>, val incomplete: Boolean,
) {
    // A local debug build can be replaced by the published build of the same commit.
    fun isAvailable(installedCode: Long): Boolean =
        code > installedCode || (BuildConfig.DEBUG && code.toLong() == installedCode)

    val runUrl get() = "https://github.com/rhythmeta/rhymes/actions/runs/$runId"
    fun apkUrl(host: String = UPDATE_PROXY) = "$host/$runUrl/artifacts/$apkId"
}

internal class UnsupportedUpdateAbi : Exception()
internal class IncompatibleUpdate : Exception()

internal class NightlyUpdates(private val context: RhymesApplication) {
    private val preferences = context.getSharedPreferences("app_updates", 0)
    var autoCheck: Boolean
        get() = preferences.getBoolean("check_at_startup", false)
        set(value) { preferences.edit().putBoolean("check_at_startup", value).apply() }

    private val repo = "rhythmeta/rhymes"
    private val directory = context.cacheDir.resolve("apk-updates")

    suspend fun check(): NightlyUpdate = withContext(Dispatchers.IO) {
        val preferProxy = context.egress.routingCountry() == "CN"
        try {
            manifest(preferProxy)
        } catch (e: Exception) {
            if (e is CancellationException || e is UnsupportedUpdateAbi) throw e
            manifest(!preferProxy)
        }
    }

    private suspend fun manifest(viaProxy: Boolean): NightlyUpdate {
        val url = if (viaProxy) proxyManifestUrl()
            else "https://nightly.link/$repo/workflows/build-apk/main/rhymes-update.zip"
        directory.mkdirs()
        val zip = File.createTempFile("nightly-", ".zip", directory)
        val data = try {
            get(url) { input ->
                zip.outputStream().use { copyLimited(input, it, 131_072L) }
            }
            ZipFile(zip).use { archive ->
                val entry = requireNotNull(archive.getEntry("update.json"))
                require(entry.size in 1..65_536L)
                archive.getInputStream(entry).use { readJson(it, 65_536L) }
            }
        } finally {
            zip.delete()
        }
        // Only manifests published before ABI splitting have a top-level universal APK.
        val packages = if (data.has("artifacts")) data.getJSONObject("artifacts") else null
        val abi = if (packages == null) null else
            Build.SUPPORTED_ABIS.firstOrNull { packages.has(it) } ?: throw UnsupportedUpdateAbi()
        val artifact = if (abi == null) data else requireNotNull(packages).getJSONObject(abi)
        val history = data.optJSONArray("changes")
        var incomplete = true
        val changes = buildList {
            for (i in 0 until minOf(history?.length() ?: 0, 20)) {
                val item = history?.optJSONObject(i) ?: continue
                val sha = item.optString("sha")
                if (sha.isNotBlank() && sha == BuildConfig.BUILD_COMMIT) {
                    incomplete = false
                    break
                }
                if (sha.matches(Regex("[0-9a-f]{40}"))) add(UpdateCommit(sha, item.optString("title").take(160)))
            }
        }
        return NightlyUpdate(
            data.getInt("versionCode"), data.getString("versionName"), data.getLong("runId"),
            artifact.getLong("bytes"), artifact.getString("sha256"), artifact.getLong("apkId"),
            data.optString("commit"), data.optString("author").take(100), data.optLong("builtAt"),
            changes, incomplete,
        ).also {
            require(it.code > 0 && it.runId > 0 && it.apkId > 0 && it.name.matches(Regex("[A-Za-z0-9.+_-]{1,40}")))
            require(it.bytes in 1..268_435_456L && it.sha256.matches(Regex("[a-f0-9]{64}")))
        }
    }

    suspend fun download(update: NightlyUpdate, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        try {
            downloadApk(update, UPDATE_PROXY, progress)
        } catch (e: Exception) {
            if (e is CancellationException || e is IncompatibleUpdate) throw e
            ensureActive()
            progress(0)
            downloadApk(update, "https://gh-proxy.org", progress)
        }
    }

    private suspend fun downloadApk(update: NightlyUpdate, host: String, progress: (Int) -> Unit): File {
        val partial = File.createTempFile("rhymes-", ".apk", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            get(update.apkUrl(host)) { input ->
                partial.outputStream().use { output ->
                    require(copyLimited(input, output, update.bytes, digest, progress) == update.bytes)
                }
            }
            progress(100)
            require(digest.digest().joinToString("") { "%02x".format(it) } == update.sha256)
            verifyPackage(partial, update)
            currentCoroutineContext().ensureActive()
            val apk = directory.resolve("rhymes.apk")
            check(partial.renameTo(apk))
            return apk
        } finally {
            partial.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(file: File, update: NightlyUpdate) {
        val manager = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val installed = manager.getPackageInfo(context.packageName, flags)
        val incoming = requireNotNull(manager.getPackageArchiveInfo(file.path, flags))
        require(incoming.packageName == context.packageName && incoming.versionName == update.name)
        require(incoming.longVersionCode == update.code.toLong() && update.isAvailable(installed.longVersionCode))
        val current = requireNotNull(installed.signingInfo).apkContentsSigners.toSet()
        val next = requireNotNull(incoming.signingInfo).apkContentsSigners.toSet()
        if (current.isEmpty() || current != next) throw IncompatibleUpdate()
    }

    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private suspend fun copyLimited(
        input: InputStream, output: OutputStream, limit: Long,
        digest: MessageDigest? = null, progress: ((Int) -> Unit)? = null,
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) return total
            total += count
            require(total <= limit)
            digest?.update(buffer, 0, count)
            output.write(buffer, 0, count)
            progress?.invoke((total * 100 / limit).toInt().coerceAtMost(99))
        }
    }

    private suspend fun readJson(input: InputStream, limit: Long): JSONObject {
        val output = ByteArrayOutputStream()
        copyLimited(input, output, limit)
        return JSONObject(output.toString("UTF-8"))
    }

    private suspend fun <T> get(url: String, read: suspend (InputStream) -> T): T {
        currentCoroutineContext().ensureActive()
        val connection = URI(url).toURL().openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "rhymes/${BuildConfig.VERSION_NAME}")
            check(connection.responseCode == 200)
            return connection.inputStream.use { read(it) }
        } finally {
            connection.disconnect()
        }
    }

    // GH-Proxy uses numeric GitHub artifact IDs. Resolve only successful main builds
    // and construct the URL locally rather than following a URL from the manifest.
    private suspend fun proxyManifestUrl(): String {
        suspend fun api(path: String) = get("$UPDATE_PROXY/https://api.github.com/repos/$repo/actions/$path") {
            readJson(it, 512 * 1024L)
        }
        val run = api("workflows/build-apk.yml/runs?branch=main&status=success&per_page=1")
            .getJSONArray("workflow_runs").getJSONObject(0).also {
                require(it.getString("head_branch") == "main" && it.getString("conclusion") == "success")
            }.getLong("id")
        require(run > 0)
        val artifacts = api("runs/$run/artifacts").getJSONArray("artifacts")
        val entry = (0 until artifacts.length()).map { artifacts.getJSONObject(it) }
            .single { it.getString("name") == "rhymes-update" && !it.getBoolean("expired") }
        val id = entry.getLong("id")
        require(id > 0)
        return "$UPDATE_PROXY/https://github.com/$repo/actions/runs/$run/artifacts/$id"
    }
}

package org.rhythmeta.rhymes

import android.os.Build
import java.io.File
import java.io.SequenceInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class ScanAsset(val name: String, val hash: String, val size: Int,
    val offset: Int = 0, val compressed: Int = size)

private val abi = Build.SUPPORTED_ABIS.firstOrNull {
    it in ortLibraries && it.contains("64") == android.os.Process.is64Bit()
}

internal enum class ScanPack(private val resource: Int, val assets: List<ScanAsset>) {
    Runtime(R.string.scan_onnx, ortLibraries[abi].orEmpty()),
    Ocr(R.string.text_shared_ocr_pp_ocrv_6, sharedOcr),
    Mai(R.string.text_maimai_song_and_score_recognition, maiModels),
    Chuni(R.string.text_chunithm_song_and_score_recognition, chuniModels);

    val label: String get() = appString(resource)
    val bytes = assets.sumOf { it.compressed.toLong() }
}

internal fun requiredPacks(game: Game) = listOf(ScanPack.Runtime, ScanPack.Ocr,
    if (game == Game.MAIMAI) ScanPack.Mai else ScanPack.Chuni)

internal data class PackStatus(val ready: Boolean = false, val progress: Int? = null, val error: String? = null)

object OrtLoader {
    private lateinit var directory: File

    @Synchronized
    internal fun prepare(files: ScanFiles) {
        directory = files.file("libonnxruntime.so").parentFile!!
        loadLibrary("onnxruntime")
        loadLibrary("onnxruntime4j_jni")
    }

    @JvmStatic fun loadLibrary(name: String) {
        require(name == "onnxruntime" || name == "onnxruntime4j_jni")
        System.load(directory.resolve(System.mapLibraryName(name)).absolutePath)
    }
}

class ScanFiles(private val root: File) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    internal val states = MutableStateFlow<Map<ScanPack, PackStatus>>(emptyMap())
    private val jobs = mutableMapOf<ScanPack, Job>()
    private val assets = ScanPack.entries.flatMap { it.assets }.associateBy { it.name }

    fun file(name: String): File {
        val asset = assets.getValue(if (name == "PaddleOCRv6Small.onnx") sharedOcr.single().name else name)
        return root.resolve(if (asset.offset > 0) "ort-1.32.0-$abi" else asset.hash).resolve(asset.name)
    }
    fun path(name: String) = file(name).absolutePath

    init {
        scope.launch {
            lock.withLock {
                ScanPack.entries.forEach { pack ->
                    val ready = pack.assets.isNotEmpty() && pack.assets.all { valid(it, file(it.name)) }
                    states.update { it + (pack to PackStatus(ready)) }
                }
            }
        }
    }

    private fun valid(asset: ScanAsset, file: File): Boolean = runCatching {
        if (file.length() != asset.size.toLong()) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        digest.digest().toHexString() == asset.hash
    }.getOrDefault(false)

    // UI actions run on the main thread. Serialize writes with the initial cache check.
    internal fun change(pack: ScanPack, remove: Boolean = false) {
        if (jobs[pack]?.isActive == true || pack.assets.isEmpty()) return
        jobs[pack] = scope.launch {
            lock.withLock {
                fun publish(status: PackStatus) = states.update { it + (pack to status) }
                publish(PackStatus(progress = 0))
                try {
                    var done = 0L
                    for (asset in pack.assets) {
                        val target = file(asset.name)
                        if (remove) {
                            check(!target.exists() || target.delete()) { appString(R.string.text_cleanup_failed) }
                        } else if (!valid(asset, target)) {
                            fetch(asset, target) { n ->
                                publish(PackStatus(progress = ((done + n.toLong() * asset.compressed / asset.size) * 100 / pack.bytes).toInt()))
                            }
                        }
                        done += asset.compressed
                    }
                    publish(PackStatus(!remove))
                } catch (e: CancellationException) {
                    publish(PackStatus())
                    throw e
                } catch (e: Exception) {
                    publish(PackStatus(error = e.localizedMessage ?: appString(R.string.text_download_failed)))
                }
            }
        }
    }

    internal fun cancel(pack: ScanPack) {
        // Stop the rest of this batch as well as the current transfer.
        jobs.filterKeys { it != pack }.values.forEach { it.cancel() }
        jobs[pack]?.cancel()
    }

    private suspend fun fetch(asset: ScanAsset, target: File, progress: (Int) -> Unit) {
        val aar = "com/microsoft/onnxruntime/onnxruntime-android/1.32.0/onnxruntime-android-1.32.0.aar"
        val urls = when {
            asset.offset > 0 -> listOf("https://maven.aliyun.com/repository/central/$aar",
                "https://repo.huaweicloud.com/repository/maven/$aar", "https://repo.maven.apache.org/maven2/$aar")
            asset in chuniModels -> listOf("https://chunithmd-models.rhythmeta.org/files/${asset.hash}")
            asset in sharedOcr -> listOf("https://models.rhythmeta.org/${asset.name}",
                "https://chunithmd-models.rhythmeta.org/files/${asset.hash}")
            else -> listOf("https://models.rhythmeta.org/${asset.name}")
        }
        target.parentFile!!.mkdirs()
        val temp = File(target.path + ".part")
        for ((index, url) in urls.withIndex()) {
            currentCoroutineContext().ensureActive()
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 12000
                connection.readTimeout = 30000
                connection.setRequestProperty("Accept-Encoding", "identity")
                val range = "${asset.offset}-${asset.offset + asset.compressed - 1}"
                if (asset.offset > 0) connection.setRequestProperty("Range", "bytes=$range")
                check(connection.responseCode == (if (asset.offset > 0) 206 else 200)) { "HTTP ${connection.responseCode}" }
                val inflater = if (asset.offset > 0) Inflater(true) else null
                try {
                    connection.inputStream.buffered().use { source ->
                        // Raw DEFLATE may need an extra trailing byte for the inflater.
                        val input = if (inflater == null) source else InflaterInputStream(
                            SequenceInputStream(source, byteArrayOf(0).inputStream()), inflater, 65536)
                        temp.delete()
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(65536)
                            var total = 0
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                check(total <= asset.size) { appString(R.string.text_unexpected_file_size) }
                                output.write(buffer, 0, n)
                                progress(total)
                            }
                        }
                    }
                } finally { inflater?.end() }
                check(valid(asset, temp)) { appString(R.string.text_file_verification_failed) }
                currentCoroutineContext().ensureActive()
                check(temp.setReadOnly() && temp.renameTo(target)) { appString(R.string.text_cannot_install_resources) }
                return
            } catch (e: Exception) {
                if (index == urls.lastIndex || e is CancellationException) throw e
            } finally {
                connection.disconnect()
                temp.delete()
            }
        }
    }
}

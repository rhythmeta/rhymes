package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.Buffer
import okio.ByteString
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

@Serializable
data class PartnerAsset(
    val file: String,
    val bytes: Long,
    val sha256: String,
    val label: String = "",
    val text: String = "",
    val translations: Map<String, String> = emptyMap(),
)

@Serializable
data class PartnerMedia(
    val version: Int,
    val id: Int,
    val animation: PartnerAsset,
    val voices: List<PartnerAsset>,
    val voiceRevision: Int = 1,
)

class PartnerStore internal constructor(private val client: HttpClient, private val dir: Path) {
    private val fs = FileSystem.SYSTEM
    private val lock = Mutex()
    private val filename = Regex("""[0-9]+(?:-[0-9]+)?-[a-f0-9]{16}\.(rhp|wav|m4a|mp3|ogg)""")
    private val origin = "$MAI_ASSETS/collections/partner-media/"

    private suspend fun download(name: String, limit: Long): ByteString =
        client.prepareGet(origin + name).execute { response ->
            require(response.status.isSuccess())
            val channel = response.bodyAsChannel()
            val output = Buffer()
            val buffer = ByteArray(32768)
            while (true) {
                val size = channel.readAvailable(buffer, 0, buffer.size)
                if (size < 0) break
                require(output.size + size <= limit)
                output.write(buffer, 0, size)
            }
            output.readByteString()
        }

    private fun write(path: Path, bytes: ByteString) {
        fs.createDirectories(dir)
        val temp = dir / (path.name + ".part")
        try {
            fs.sink(temp).buffer().use { it.write(bytes) }
            fs.atomicMove(temp, path)
        } finally {
            fs.delete(temp, mustExist = false)
        }
    }

    private fun parse(id: Int, bytes: ByteString): PartnerMedia {
        val media = catalogJson.decodeFromString(PartnerMedia.serializer(), bytes.utf8())
        require(media.version == 1 && media.id == id && media.animation.file.endsWith(".rhp"))
        for (asset in media.voices + media.animation) {
            require(asset.file.startsWith("$id-") && filename.matches(asset.file))
            require(asset.bytes in 1..20_000_000L && asset.sha256.length == 64)
        }
        return media
    }

    // Show the offline snapshot immediately, then discover new animations and voice clips.
    fun media(id: Int) = flow {
        val path = dir / "$id.json"
        val cached = runCatching { parse(id, fs.read(path) { readByteString() }) }.getOrNull()
        if (cached != null) emit(cached)
        val fresh = try {
            val bytes = download(path.name, 256_000)
            parse(id, bytes).also {
                if (it != cached) lock.withLock { write(path, bytes) }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (cached == null) throw e else return@flow }
        if (fresh != cached) emit(fresh)
    }.flowOn(Dispatchers.IO)

    suspend fun localFile(asset: PartnerAsset): String = withContext(Dispatchers.IO) {
        require(filename.matches(asset.file) && asset.bytes in 1..20_000_000L)
        val path = dir / asset.file
        lock.withLock {
            if (fs.metadataOrNull(path)?.size != asset.bytes ||
                fs.read(path) { readByteString().sha256().hex() } != asset.sha256) {
                val bytes = download(asset.file, asset.bytes)
                require(bytes.size.toLong() == asset.bytes && bytes.sha256().hex() == asset.sha256)
                write(path, bytes)
            }
            path.toString()
        }
    }
}

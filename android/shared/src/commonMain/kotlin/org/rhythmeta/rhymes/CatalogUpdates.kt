package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import kotlin.time.TimeSource

enum class UpdateStage { RESTORING, IDLE, CHECKING, AVAILABLE, DOWNLOADING, VERIFYING, APPLYING, READY, FAILED, CANCELLED }

data class BundleStatus(
    val stage: UpdateStage = UpdateStage.RESTORING,
    val installed: InstalledCatalog? = null,
    val remote: BundleManifest? = null,
    val downloaded: Long = 0,
    val total: Long? = null,
    val bytesPerSecond: Long = 0,
    val error: String? = null,
) {
    val busy get() = stage in setOf(UpdateStage.RESTORING, UpdateStage.CHECKING, UpdateStage.DOWNLOADING,
        UpdateStage.VERIFYING, UpdateStage.APPLYING)
    val progress get() = total?.takeIf { it > 0 }?.let { (downloaded.toFloat() / it).coerceIn(0f, 1f) }
}

private const val MAX_BUNDLE = 64L * 1024 * 1024
private const val MAX_MANIFEST = 256 * 1024
private class TransferError(message: String) : Exception(message)

internal const val MAI_ASSETS = "https://maimaid-assets.rhythmeta.org"

/** One updater per application. Screen changes do not interrupt a transfer. */
class CatalogUpdates(directory: String) {
    private val client = HttpClient {
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 45_000
            requestTimeoutMillis = 300_000
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stores = Game.entries.associateWith { game ->
        GameStore(game, directory.toPath() / game.name.lowercase(), client, scope)
    }

    val previews = ChartPreviews(client)
    val partners = PartnerStore(client, directory.toPath() / "maimai" / "partner-media")
    val collectibleVoices = CollectibleVoiceStore(client, directory.toPath())

    fun status(game: Game) = stores.getValue(game).status
    fun covers(game: Game) = stores.getValue(game).covers.progress
    fun retryCovers(game: Game) = stores.getValue(game).retryCovers()
    suspend fun checkAll() = stores.values.mapNotNull { it.start(download = false) }.joinAll()
    fun update(game: Game, reinstall: Boolean = false) { stores.getValue(game).start(true, reinstall) }
    fun updateAll() = Game.entries.forEach { update(it) }
    fun cancel(game: Game) = stores.getValue(game).cancel()
    fun close() {
        scope.cancel()
        client.close()
    }
}

private class GameStore(
    private val game: Game,
    private val dir: Path,
    private val client: HttpClient,
    private val scope: CoroutineScope,
) {
    private val origin = when (game) {
        Game.MAIMAI -> MAI_ASSETS
        Game.ONGEKI -> ONGEKI_ASSETS
        Game.CHUNITHM -> "https://chunithmd-assets.rhythmeta.org"
    }
    private val fs = FileSystem.SYSTEM
    private val current = dir / "current.bundle"
    private val pending = dir / "pending.bundle"
    private val mutable = MutableStateFlow(BundleStatus())
    val status = mutable.asStateFlow()
    private val task = MutableStateFlow<Job?>(null)
    val covers = CoverStore(dir / "covers", client, scope)
    fun retryCovers() {
        scope.launch { mutable.value.installed?.let { covers.sync(it) } }
    }

    private val restored = scope.launch {
        try {
            fs.createDirectories(dir)
            fs.delete(pending, mustExist = false)
            val catalog = if (fs.exists(current)) readSnapshot(current) else null
            if (catalog != null) covers.sync(catalog)
            mutable.value = BundleStatus(UpdateStage.IDLE, installed = catalog)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            mutable.value = BundleStatus(UpdateStage.FAILED, error = SharedMessage.CannotReadLocalLibraryDownloadAgain())
        }
    }

    fun start(download: Boolean, reinstall: Boolean = false): Job? {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            restored.join()
            try {
                mutable.update { BundleStatus(UpdateStage.CHECKING, installed = it.installed) }
                val response = client.get("$origin/manifest.json")
                if (!response.status.isSuccess()) throw TransferError(SharedMessage.CheckFailedHttp(response.status.value))
                val text = response.bodyAsText()
                val manifest = BundleManifest.parse(game, text)
                val header = text.encodeToByteArray()
                require(header.size in 1..MAX_MANIFEST && (manifest.bytes ?: 0L) <= MAX_BUNDLE)
                mutable.update { it.copy(remote = manifest, total = manifest.bytes) }
                val local = mutable.value.installed?.manifest
                if (!reinstall && local?.digest == manifest.digest && local != null) {
                    if (download && covers.progress.value.failed > 0) retryCovers()
                    mutable.update { it.copy(stage = UpdateStage.READY) }
                } else if (!download) {
                    mutable.update { it.copy(stage = UpdateStage.AVAILABLE) }
                } else {
                    transfer(manifest, header)
                    currentCoroutineContext().ensureActive()
                    mutable.update { it.copy(stage = UpdateStage.VERIFYING) }
                    val catalog = readSnapshot(pending)
                    currentCoroutineContext().ensureActive()
                    mutable.update { it.copy(stage = UpdateStage.APPLYING) }
                    fs.atomicMove(pending, current)
                    covers.sync(catalog)
                    mutable.update { it.copy(stage = UpdateStage.READY, installed = catalog) }
                }
            } catch (e: CancellationException) {
                mutable.update { it.copy(stage = UpdateStage.CANCELLED) }
                throw e
            } catch (e: Exception) {
                val message = when {
                    e is TransferError -> e.message
                    mutable.value.stage == UpdateStage.APPLYING -> SharedMessage.CannotSaveLibraryCheckAvailableStorage()
                    mutable.value.stage == UpdateStage.VERIFYING || e is IllegalArgumentException -> SharedMessage.VerificationFailedDownloadAgain()
                    else -> SharedMessage.RequestFailedCheckConnectionAndStorageThen()
                }
                mutable.update { it.copy(stage = UpdateStage.FAILED, error = message) }
            } finally {
                runCatching { fs.delete(pending, mustExist = false) }
            }
        }
        if (task.compareAndSet(null, job)) {
            job.invokeOnCompletion { task.compareAndSet(job, null) }
            job.start()
            return job
        }
        job.cancel()
        return task.value
    }

    fun cancel() {
        if (mutable.value.stage == UpdateStage.DOWNLOADING) task.value?.cancel()
    }

    private suspend fun transfer(manifest: BundleManifest, header: ByteArray) {
        mutable.update { it.copy(stage = UpdateStage.DOWNLOADING) }
        client.prepareGet(origin + manifest.bundle).execute { response ->
            if (!response.status.isSuccess()) throw TransferError(SharedMessage.DownloadFailedHttp(response.status.value))
            val total = manifest.bytes ?: response.contentLength()?.takeIf { it > 0 }
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(64 * 1024)
            val start = TimeSource.Monotonic.markNow()
            var last = 0L
            var count = 0L
            // Keep the original JSON and its exact manifest together for a single atomic commit.
            fs.sink(pending).buffer().use { sink ->
                sink.writeInt(header.size).write(header)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = channel.readAvailable(buffer, 0, buffer.size)
                    if (n < 0) break
                    if (n == 0) continue
                    count += n
                    require(count <= MAX_BUNDLE && count <= (manifest.bytes ?: MAX_BUNDLE))
                    sink.write(buffer, 0, n)
                    val elapsed = start.elapsedNow().inWholeMilliseconds
                    if (elapsed - last >= 150) {
                        mutable.update { it.copy(downloaded = count, total = total, bytesPerSecond = count * 1000 / elapsed) }
                        last = elapsed
                    }
                }
            }
            mutable.update { it.copy(downloaded = count, total = total ?: count) }
        }
    }

    private fun readSnapshot(path: Path): InstalledCatalog = fs.source(path).buffer().use { source ->
        val headerSize = source.readInt()
        require(headerSize in 1..MAX_MANIFEST)
        val manifest = BundleManifest.parse(game, source.readUtf8(headerSize.toLong()))
        val size = requireNotNull(fs.metadata(path).size) - headerSize - 4L
        require(size in 1..MAX_BUNDLE && (manifest.bytes == null || manifest.bytes == size))
        val bytes = source.readByteString(size)
        if (game != Game.MAIMAI) require(bytes.sha256().hex() == manifest.sha256)
        val payload = catalogJson.decodeFromString(BundlePayload.serializer(), bytes.utf8())
        val catalog = payload.apply(game, manifest)
        if (game == Game.MAIMAI) catalog.collectibles.forEach { it.correctMaiNames() }
        catalog
    }
}

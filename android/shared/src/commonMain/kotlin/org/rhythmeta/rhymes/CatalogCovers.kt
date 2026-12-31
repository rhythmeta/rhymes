package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use
import kotlin.time.TimeSource

class CatalogCover internal constructor(internal val name: String, internal val urls: List<String>) {
    internal val location = MutableStateFlow(urls.lastOrNull())
    val model = location.asStateFlow()
}

data class CoverProgress(
    val total: Int = 0,
    val saved: Int = 0,
    val failed: Int = 0,
    val active: Boolean = false,
    val bytesPerSecond: Long = 0,
) {
    val fraction get() = if (total == 0) 0f else saved.toFloat() / total
}

internal fun RawCatalog.covers(game: Game, assets: BundleManifest.Assets?): Map<String, CatalogCover> {
    val bases = when (game) {
        Game.MAIMAI -> listOf(assets?.coverBaseUrl, assets?.coverFallbackBaseUrl)
        Game.CHUNITHM, Game.ONGEKI -> listOf(assets?.jacketBaseUrl)
    }.filterNotNull().filter { it.startsWith("https://") }.distinct()
    val safeName = Regex("[a-zA-Z0-9_-]{1,200}\\.png")
    return songs.mapNotNull { it.imageName }.filter { safeName.matches(it) }.distinct()
        .associateWith { name -> CatalogCover(name, bases.map { "${it.trimEnd('/')}/$name" }) }
}

internal class CoverStore(private val dir: Path, private val client: HttpClient, private val scope: CoroutineScope) {
    private val fs = FileSystem.SYSTEM
    private val lock = Mutex()
    private val mutable = MutableStateFlow(CoverProgress())
    val progress = mutable.asStateFlow()
    private var task: Job? = null

    // Only the bundle store schedules work. Cancel obsolete queues before scanning a replacement.
    suspend fun sync(catalog: InstalledCatalog) = lock.withLock {
        task?.cancelAndJoin()
        val covers = catalog.covers.values
        mutable.value = CoverProgress(total = covers.size, active = covers.isNotEmpty())
        task = scope.launch {
            try {
                fs.createDirectories(dir)
                val existing = fs.list(dir).mapTo(mutableSetOf()) { it.name }
                val missing = covers.filter { cover ->
                    if (cover.name in existing) cover.location.value = (dir / cover.name).toString()
                    cover.name !in existing
                }
                mutable.update { it.copy(saved = covers.size - missing.size) }
                coroutineScope {
                    val transferred = MutableStateFlow(0L)
                    val meter = launch {
                        var last = TimeSource.Monotonic.markNow()
                        while (isActive) {
                            delay(1000)
                            val bytes = transferred.getAndUpdate { 0L }
                            val elapsed = last.elapsedNow().inWholeMilliseconds.coerceAtLeast(1)
                            last = TimeSource.Monotonic.markNow()
                            mutable.update { it.copy(bytesPerSecond = bytes * 1000 / elapsed) }
                        }
                    }
                    val workers = 6
                    coroutineScope {
                        repeat(workers) { worker ->
                            launch {
                                for (i in worker until missing.size step workers) {
                                    ensureActive()
                                    val success = download(missing[i]) { n -> transferred.update { it + n } }
                                    mutable.update { if (success) it.copy(saved = it.saved + 1)
                                        else it.copy(failed = it.failed + 1) }
                                }
                            }
                        }
                    }
                    meter.cancel()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update { it.copy(failed = it.total - it.saved) }
            } finally {
                mutable.update { it.copy(active = false, bytesPerSecond = 0) }
            }
        }
    }

    private suspend fun download(cover: CatalogCover, onBytes: (Int) -> Unit): Boolean {
        val target = dir / cover.name
        val temp = dir / (cover.name + ".part")
        for (url in cover.urls) {
            try {
                client.prepareGet(url).execute { response ->
                    check(response.status.isSuccess())
                    val channel = response.bodyAsChannel()
                    val buffer = ByteArray(32 * 1024)
                    var size = 0
                    fs.sink(temp).buffer().use { sink ->
                        while (true) {
                            val n = channel.readAvailable(buffer, 0, buffer.size)
                            if (n < 0) break
                            onBytes(n)
                            size += n
                            check(size <= 8 * 1024 * 1024)
                            sink.write(buffer, 0, n)
                        }
                    }
                    fs.source(temp).buffer().use { source ->
                        val signature = source.readInt()
                        check(signature == 0x89504e47.toInt() || signature ushr 16 == 0xffd8 ||
                            signature == 0x52494646)
                    }
                }
                fs.atomicMove(temp, target)
                cover.location.value = target.toString()
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
            } finally {
                runCatching { fs.delete(temp, mustExist = false) }
            }
        }
        return false
    }
}

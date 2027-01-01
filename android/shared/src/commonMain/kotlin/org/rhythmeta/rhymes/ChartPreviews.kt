package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import okio.FileSystem
import okio.HashingSink
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.preview.chuni.*
import org.rhythmeta.rhymes.preview.mai.*

private const val ONGEKI_PREVIEW_ASSETS = "https://rhymes-ongeki-preview.cqbe.workers.dev"

@kotlinx.serialization.Serializable
private class OngekiFiles(val audio: String, val sheets: Map<String, String>)

internal const val CHUNI_ASSETS = "https://chusandump.rhythmeta.org"

fun Profile.chuniPreviewTitle(): String =
    title.trim().replace('\r', ' ').replace('\n', ' ').ifBlank { "NEW COMER" }

sealed class PreviewData(val duration: Float, val track: String?, val lead: Float) {
    class Mai(val maidata: String, val chart: Chart, val timeline: TimingTimeline, val asset: ChartAssetIndex.File?) : PreviewData(
        maxOf(timeline.msFromBeat(chart.measures * 4.0) + 500, chart.endTimeMs + 1500).toFloat(),
        asset?.path, chart.leadInMs.toFloat()
    )
    sealed class Vorbis(val chart: PreviewChart, url: String?) : PreviewData(chart.durationMs.toFloat(), url, 0f)
    class Chuni(chart: PreviewChart, url: String) : Vorbis(chart, url)
    class Ongeki(chart: PreviewChart, url: String?, val ogkr: String, val sheet: CatalogChart) : Vorbis(chart, url) {
        val field = org.rhythmeta.rhymes.preview.ongeki.OngekiField(this)
    }
}

class PreviewChoice internal constructor(val sheet: CatalogChart, internal val read: suspend () -> PreviewData)

class ChartPreviews internal constructor(private val client: HttpClient) {
    private val lock = Mutex()
    private var mai: ChartAssetIndex? = null
    private var chuni: PreviewIndex? = null
    private val files = linkedMapOf<String, String>()

    private suspend fun text(url: String, asset: ChartAssetIndex.File? = null): String {
        files[url]?.let { return it }
        val response = client.get(url)
        if (response.status.value == 404) throw ChartUnavailable()
        check(response.status.value == 200)
        val bytes = response.bodyAsBytes()
        if (asset != null) {
            check(bytes.size.toLong() == asset.size && BackupCodec.sha256(bytes).equals(asset.sha256, true))
        }
        val source = bytes.decodeToString()
        if (files.size >= 8) files.remove(files.keys.first())
        files[url] = source
        return source
    }

    suspend fun options(game: Game, song: CatalogSong, type: String): List<PreviewChoice> =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val list = when (game) {
                    Game.MAIMAI -> maiChoices(song, type)
                    Game.CHUNITHM -> chuniChoices(song, type)
                    Game.ONGEKI -> ongekiChoices(song, type)
                }
                list.ifEmpty { throw ChartUnavailable() }
            }
        }

    suspend fun load(choice: PreviewChoice): PreviewData =
        withContext(Dispatchers.Default) { lock.withLock { choice.read() } }

    private suspend fun maiChoices(song: CatalogSong, type: String): List<PreviewChoice> {
        val index = mai ?: catalogJson.decodeFromString(ChartAssetIndex.serializer(),
            text("$MAI_ASSETS/chart-assets/index.json")).also { mai = it }
        val entries = song.charts.mapNotNull { sheet ->
            val entry = ChartAssetIdResolver.candidates(sheet.providerId, sheet.type)
                .firstNotNullOfOrNull(index::entryFor) ?: return@mapNotNull null
            sheet to entry
        }
        val audio = entries.sortedBy { it.second.id }.firstNotNullOfOrNull { it.second.files.audio }
            ?.takeIf { it.path.startsWith("/chart-assets/files/") && it.path.endsWith(".mp3") &&
                it.sha256.matches(Regex("[a-fA-F0-9]{64}")) }
        val levels = listOf("BAS", "ADV", "EXP", "MAS", "Re:M")
        val slotsByPath = mutableMapOf<String, Set<Int>>()
        return entries.filter { it.first.type == type }.mapNotNull { (sheet, entry) ->
            val file = entry.files.maidata ?: return@mapNotNull null
            require(file.path.startsWith("/chart-assets/files/") && file.path.endsWith(".txt"))
            val source = text(MAI_ASSETS + file.path, file)
            val slots = slotsByPath.getOrPut(file.path) { SimaiParser.availableDifficulties(source) }
            val slot = if (sheet.level() == "宴") {
                if (7 in slots) 7 else slots.maxOrNull()
            } else levels.indexOf(sheet.level()).takeIf { it >= 0 }?.plus(2)
            if (slot == null || slot !in slots) return@mapNotNull null
            slot to PreviewChoice(sheet) {
                val chart = SimaiParser.parse(source, slot)
                PreviewData.Mai(source, chart, TimingTimeline.fromChart(chart), audio)
            }
        }.sortedBy { it.first }.map { it.second }
    }

    private suspend fun ongekiChoices(song: CatalogSong, type: String): List<PreviewChoice> {
        require(song.id.matches(Regex("og-[0-9a-f]+")))
        val files = catalogJson.decodeFromString(OngekiFiles.serializer(),
            text("$ONGEKI_PREVIEW_ASSETS/charts/${song.id}.json"))
        val audio = files.audio.takeIf { it.matches(Regex("[0-9]+")) }?.let { "ongeki/$it.ogg" }
        return song.charts.filter { it.type == type }.mapNotNull { sheet ->
            val source = files.sheets[sheet.difficulty.lowercase()] ?: return@mapNotNull null
            PreviewChoice(sheet) {
                val timeline = ogkrTimeline(source, song.title, song.artist, sheet.levelLabel.orEmpty(),
                    files.audio.toIntOrNull() ?: 0)
                PreviewData.Ongeki(timeline, audio, source, sheet)
            }
        }
    }

    private suspend fun chuniChoices(song: CatalogSong, type: String): List<PreviewChoice> {
        val index = chuni ?: PreviewIndex.parse(text("$CHUNI_ASSETS/music.json")).also { chuni = it }
        return index.options(song, type).map { option ->
            val sheet = song.charts.first { it.type == type && it.difficulty == option.label }
            PreviewChoice(sheet) {
                val chart = C2s.parse(text("$CHUNI_ASSETS/${option.chartPath}"), option.level, option.id,
                    option.title, option.artist, option.rating, option.stars, option.version)
                PreviewData.Chuni(chart, option.audioPath)
            }
        }
    }

    suspend fun streamMai(asset: ChartAssetIndex.File, destination: String, chunk: (ByteArray, Int, Int) -> Unit) {
        require(asset.path.startsWith("/chart-assets/files/") && asset.path.endsWith(".mp3"))
        stream(MAI_ASSETS + asset.path, destination, asset, {}, chunk)
    }

    suspend fun streamChuni(audioPath: String, cacheDirectory: String, cacheFileName: String,
                            onTotalBytes: (Long) -> Unit, onChunk: (ByteArray, Int, Int) -> Unit) {
        if (audioPath.startsWith("ongeki/")) {
            val file = audioPath.substringAfter('/')
            require(file.matches(Regex("[0-9]+[.]ogg")) && cacheFileName == file)
            return stream("$ONGEKI_PREVIEW_ASSETS/audio/$file", "$cacheDirectory/$file", null, onTotalBytes, onChunk)
        }
        require(audioPath.matches(Regex("""audio/\d+\.ogg""")) && cacheFileName == audioPath.substringAfter('/'))
        stream("$CHUNI_ASSETS/$audioPath", "$cacheDirectory/$cacheFileName", null, onTotalBytes, onChunk)
    }

    // prepareGet keeps Ktor from buffering the response before handing it to the decoder.
    private suspend fun stream(url: String, destination: String, asset: ChartAssetIndex.File?,
                               total: (Long) -> Unit, chunk: (ByteArray, Int, Int) -> Unit) = withContext(Dispatchers.IO) {
        val fs = FileSystem.SYSTEM
        val temp = "$destination.${kotlin.random.Random.nextLong()}.part".toPath()
        try {
            client.prepareGet(url).execute { response ->
                check(response.status.value == 200)
                val expected = asset?.size ?: response.contentLength() ?: -1L
                total(expected)
                val input = response.bodyAsChannel()
                val buffer = ByteArray(65536)
                var count = 0L
                val sink = HashingSink.sha256(fs.sink(temp))
                sink.buffer().use { output ->
                    while (true) {
                        val n = input.readAvailable(buffer, 0, buffer.size)
                        if (n < 0) break
                        if (n == 0) continue
                        count += n
                        check(expected < 0 || count <= expected)
                        output.write(buffer, 0, n)
                        chunk(buffer, 0, n)
                    }
                }
                check(count > 0 && (expected < 0 || count == expected))
                if (asset != null) check(sink.hash.hex().equals(asset.sha256, true))
                fs.atomicMove(temp, destination.toPath())
            }
        } finally {
            fs.delete(temp, mustExist = false)
        }
    }
}

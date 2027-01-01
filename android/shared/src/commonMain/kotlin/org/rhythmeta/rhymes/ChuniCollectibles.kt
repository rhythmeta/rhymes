package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.protobuf.ProtoNumber
import okio.FileSystem
import okio.Path

val chuniCollectibleKinds = listOf("trophy", "namePlate", "characters", "avatarAccessory", "mapIcon", "systemVoice", "uiframe")
private val artwork = Regex("""[a-zA-Z]+/[a-zA-Z0-9_-]+\.(png|webp)""")
private val voiceFile = Regex("""systemVoice/[0-9]+/[0-9]+\.ogg""")

internal fun chuniImageUrl(kind: String, path: String?): String? =
    path?.takeIf { it.startsWith("$kind/") && artwork.matches(it) }?.let { "$CHUNI_ASSETS/$it" }

const val PREVIEW_PENGUIN_ID = 114514
const val PREVIEW_PENGUIN_IMAGE = "asset:///collectibles/114514.png"

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class ChuniPreviewAppearance(
    @ProtoNumber(1) val namePlateId: Int = 1,
    @ProtoNumber(2) val characterId: Int = PREVIEW_PENGUIN_ID,
    @ProtoNumber(3) val characterImage: String = "",
) {
    // The preview pack already includes both defaults. Store only the relative
    // illustration path so rank art can be restored without loading the catalog.
    val namePlateUrl get() = if (namePlateId == 1) null else chuniImageUrl("namePlate", "namePlate/$namePlateId.png")
    val characterUrl get() = if (characterId == PREVIEW_PENGUIN_ID) null else chuniImageUrl("characters", characterImage)

    fun withItem(item: Collectible, variant: ChuniIllustration? = null): ChuniPreviewAppearance = when (item.kind) {
        "namePlate" -> copy(namePlateId = item.id)
        "characters" -> copy(characterId = item.id, characterImage = variant?.images?.firstOrNull() ?: item.image.orEmpty())
        else -> error("Unsupported preview item")
    }
}

@Serializable
class ChuniIllustration(val charaName: String, val rank: Int, val images: List<String>) {
    val url get() = chuniImageUrl("characters", images.firstOrNull())
}

@Serializable
class ChuniVoice(val cue: String, val path: String)

@Serializable
class ChuniExtras(
    val illustrator: String? = null, val variants: List<ChuniIllustration> = emptyList(),
    val characters: List<String> = emptyList(), val voices: List<ChuniVoice> = emptyList(),
    val labels: Map<String, String> = emptyMap(), val texture: String? = null,
)

@Serializable
private class ManifestIndex(val schemaVersion: Int, val generatedAt: String, val data: Map<String, String>)

@Serializable
private class CollectionIndex(
    val schemaVersion: Int, val items: List<Entry>, val voiceTypes: Map<String, String> = emptyMap(),
)

@Serializable
private class Requirement(
    val musicData: Target? = null, val playMusicData: Target? = null, val charaData: Target? = null,
)

@Serializable
private class Target(
    val musicName: String? = null, val musicNames: List<String> = emptyList(), val charaName: String? = null,
)

private val translationLanguages = listOf("en", "zh-Hans", "zh-Hant")

@Serializable
private class TranslationFile(val revision: String, val strings: Map<String, String>)

@Serializable
private class Entry(
    val id: Int, val name: String, val explainText: String? = null, val rareType: Int? = null,
    val image: String? = null, val images: List<String> = emptyList(), val texture: String? = null,
    val works: String? = null, val illustratorName: String? = null,
    val additionalImages: List<ChuniIllustration> = emptyList(), val voices: List<ChuniVoice> = emptyList(),
    val conditions: List<Requirement> = emptyList(),
) {
    fun convert(kind: String, labels: Map<String, String>, dictionaries: Map<String, TranslationFile>): Collectible {
        val text = explainText?.trim()?.takeUnless { it.isEmpty() || it == "-" }
        val names = conditions.flatMap { listOfNotNull(it.musicData?.musicName) + it.playMusicData?.musicNames.orEmpty() }
        val characters = conditions.mapNotNull { it.charaData?.charaName }.distinct()
        val extras = if (characters.isEmpty() && kind !in listOf("characters", "systemVoice", "avatarAccessory")) null
            else ChuniExtras(illustratorName, additionalImages, characters,
                voices.filter { voiceFile.matches(it.path) }, labels, chuniImageUrl(kind, texture))
        // Dictionary keys are the original Japanese strings, not item IDs.
        val translations = buildMap {
            for ((language, file) in dictionaries) {
                fun translated(source: String?): String? {
                    if (source.isNullOrBlank()) return null
                    return (file.strings[source] ?: file.strings[source.trim()])?.trim()
                        ?.takeUnless { it.isEmpty() || it == source.trim() || it == "-" }
                }
                val title = translated(name)
                val explanation = translated(explainText).takeIf { text != null }
                val work = translated(works)
                val illustrator = translated(illustratorName)
                if (title == null && explanation == null && work == null && illustrator == null) continue
                put(language, CollectibleTranslation(
                    name = title, condition = explanation.takeIf { kind == "trophy" },
                    description = explanation.takeUnless { kind == "trophy" }, genre = work, illustrator = illustrator,
                ))
            }
        }
        return Collectible(kind, id, name, translations = translations, rare = rareType?.toString(), image = image ?: images.firstOrNull(),
            condition = text.takeIf { kind == "trophy" }, description = text.takeUnless { kind == "trophy" },
            genre = works, songs = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { CollectibleSong(null, it) },
            chuni = extras)
    }
}

class ChuniCollectibleStore internal constructor(private val client: HttpClient, private val dir: Path) {
    private val fs = FileSystem.SYSTEM
    private val lock = Mutex()
    private var trophies: List<Collectible>? = null

    // Legacy profiles only carry text. Never guess between identical titles with different frames.
    suspend fun previewTrophy(profile: Profile): Collectible? = withContext(Dispatchers.IO) {
        if (profile.game != Game.CHUNITHM || profile.title.isBlank()) return@withContext null
        val local = lock.withLock {
            trophies ?: runCatching {
                parse("trophy", fs.read(dir / "trophy.json") { readByteArray() })
            }.getOrNull()?.also { trophies = it }
        }
        val id = profile.trophyId
        if (id == null) return@withContext local?.singleOrNull { it.name == profile.title }
        val items = local ?: records(includeTranslations = false).first()
        items.firstOrNull { it.kind == "trophy" && it.id == id && it.name == profile.title }
    }

    private suspend fun fetch(file: String): ByteArray {
        val response = client.get("$CHUNI_ASSETS/$file")
        check(response.status.value == 200)
        return response.bodyAsBytes()
    }

    private fun save(path: Path, data: ByteArray) {
        fs.createDirectories(dir)
        val temp = dir / (path.name + ".part")
        try {
            fs.write(temp) { write(data) }
            fs.atomicMove(temp, path)
        } finally {
            fs.delete(temp, mustExist = false)
        }
    }

    private fun dictionary(file: String): TranslationFile? = runCatching {
        catalogJson.decodeFromString<TranslationFile>(fs.read(dir / file) { readUtf8() })
    }.getOrNull()

    // Keep optional dictionaries independent of the mandatory catalog. A missing or
    // broken translation must never prevent reading the original or other languages.
    private suspend fun refreshTranslations(kind: String, revision: String): Boolean {
        var changed = false
        for (language in translationLanguages) {
            val file = "$kind.$language.json"
            val cached = dictionary(file)
            if (cached?.revision == revision) continue
            try {
                val response = client.get("$CHUNI_ASSETS/$file")
                val strings = when (response.status.value) {
                    200 -> catalogJson.decodeFromString<Map<String, String>>(response.bodyAsBytes().decodeToString())
                    404 -> cached?.strings.orEmpty()
                    else -> continue
                }
                save(dir / file, catalogJson.encodeToString(TranslationFile(revision, strings)).encodeToByteArray())
                if (strings != cached?.strings.orEmpty()) changed = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the last good file and retry on the next visit.
            }
        }
        return changed
    }

    private fun parse(kind: String, data: ByteArray, includeTranslations: Boolean = false): List<Collectible> {
        val index = catalogJson.decodeFromString<CollectionIndex>(data.decodeToString())
        require(index.schemaVersion == 1 && index.items.isNotEmpty())
        val dictionaries = if (!includeTranslations) emptyMap() else buildMap {
            for (language in translationLanguages) {
                dictionary("$kind.$language.json")?.let { put(language, it) }
            }
        }
        return index.items.map { it.convert(kind, index.voiceTypes, dictionaries) }
    }

    // Publish the manifest only after every file has been downloaded and decoded.
    fun records() = records(includeTranslations = true)

    private fun records(includeTranslations: Boolean) = flow {
        lock.withLock {
            val manifest = dir / "manifest.json"
            fun readItems(kind: String) = parse(kind, fs.read(dir / "$kind.json") { readByteArray() }, includeTranslations)
            val cached = runCatching {
                val old = catalogJson.decodeFromString<ManifestIndex>(fs.read(manifest) { readUtf8() })
                old to chuniCollectibleKinds.flatMap(::readItems)
            }.getOrNull()
            if (cached != null) {
                trophies = cached.second.filter { it.kind == "trophy" }
                emit(cached.second)
            }
            val raw = fetch("manifest.json")
            val index = catalogJson.decodeFromString<ManifestIndex>(raw.decodeToString())
            require(index.schemaVersion == 1)
            val fresh = if (cached?.first?.generatedAt == index.generatedAt) {
                cached.second
            } else {
                val downloaded = coroutineScope {
                    chuniCollectibleKinds.map { kind ->
                        async {
                            val file = index.data.getValue(kind)
                            require(file == "$kind.json")
                            val bytes = fetch(file)
                            val items = parse(kind, bytes, includeTranslations)
                            save(dir / "$file.new", bytes)
                            items
                        }
                    }.awaitAll().flatten()
                }
                fs.delete(manifest, mustExist = false)
                for (kind in chuniCollectibleKinds) fs.atomicMove(dir / "$kind.json.new", dir / "$kind.json")
                save(manifest, raw)
                downloaded
            }
            if (fresh !== cached?.second) {
                trophies = fresh.filter { it.kind == "trophy" }
                emit(fresh)
            }
            if (!includeTranslations) return@withLock
            val changed = coroutineScope {
                chuniCollectibleKinds.map { kind ->
                    async { kind.takeIf { refreshTranslations(kind, index.generatedAt) } }
                }.awaitAll().filterNotNull()
            }
            if (changed.isNotEmpty()) {
                val groups = fresh.groupBy { it.kind }
                val localized = chuniCollectibleKinds.flatMap { kind ->
                    if (kind in changed) readItems(kind) else groups.getValue(kind)
                }
                trophies = localized.filter { it.kind == "trophy" }
                emit(localized)
            }
        }
    }.flowOn(Dispatchers.IO)

}

class CollectibleVoiceStore internal constructor(private val client: HttpClient, private val root: Path) {
    private val fs = FileSystem.SYSTEM
    private val voiceLock = Mutex()
    private val ongekiVoice = Regex("""voices/[0-9a-f]{64}\.ogg""")

    suspend fun localVoice(voice: ChuniVoice): String = withContext(Dispatchers.IO) {
        val ongeki = ongekiVoice.matches(voice.path)
        require(ongeki || voiceFile.matches(voice.path))
        val dir = root / (if (ongeki) "ongeki" else "chunithm") / "collectibles"
        val base = if (ongeki) ONGEKI_ASSETS else CHUNI_ASSETS
        val file = dir / voice.path.replace('/', '-')
        voiceLock.withLock {
            if (!fs.exists(file)) {
                val response = client.get("$base/${voice.path}")
                check(response.status.value == 200)
                val data = response.bodyAsBytes()
                require(data.size > 4 && data.decodeToString(0, 4) == "OggS")
                fs.createDirectories(dir)
                val temp = dir / (file.name + ".part")
                try {
                    fs.write(temp) { write(data) }
                    fs.atomicMove(temp, file)
                } finally {
                    fs.delete(temp, mustExist = false)
                }
            }
        }
        file.toString()
    }
}

package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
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
        "namePlate", "ogPlate" -> copy(namePlateId = item.id)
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

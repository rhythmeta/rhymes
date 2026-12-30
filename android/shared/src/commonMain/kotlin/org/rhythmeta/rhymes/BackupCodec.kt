@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
package org.rhythmeta.rhymes

import org.rhythmeta.rhymes.SharedMessage
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import okio.BufferedSource
import okio.ByteString.Companion.toByteString
import okio.GzipSource
import okio.buffer
import okio.use
import kotlin.time.Clock
import kotlin.uuid.Uuid

expect fun gzipBackup(bytes: ByteArray, compress: Boolean): ByteArray
expect fun secureRandomBytes(count: Int): ByteArray

val Game.backupName get() = if (this == Game.MAIMAI) "maimaid" else "chunithmd"

class BackupImportError(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun checkBackup(valid: Boolean, message: String) {
    if (!valid) throw BackupImportError(message)
}

internal const val TRANSFER_KEY = "rhymes.transferred"

object BackupCodec {
    const val MAX_COMPRESSED = 64 * 1024 * 1024
    const val MAX_RAW = 512 * 1024 * 1024
    private const val RHY1 = 0x52485931
    private const val MAGIC = "RHYTHMETA_BACKUP"
    fun sha256(bytes: ByteArray) = bytes.toByteString().sha256().hex()

    private fun parse(bytes: ByteArray, game: String): BackupSnapshot {
        val value = try {
            ProtoBuf.decodeFromByteArray<BackupSnapshot>(bytes)
        } catch (e: IllegalArgumentException) {
            throw BackupImportError(SharedMessage.CannotParseBackupProtobuf(game), e)
        }
        checkBackup(value.game == game && value.magic == MAGIC && value.formatVersion == 1,
            SharedMessage.IncorrectBackupIdentifierOrVersion(game))
        checkBackup(value.profiles.size in 1..10000 && value.profiles.count { it.active } == 1,
            SharedMessage.BackupMustContainExactlyOneActiveProfile(game))
        fun ids(values: List<String>, kind: String): Set<String> {
            val seen = mutableSetOf<String>()
            values.forEachIndexed { index, id ->
                checkBackup(id.isNotBlank() && id.length <= 128 && seen.add(id),
                    SharedMessage.EntryInvalidOrDuplicateId(kind, index + 1))
            }
            return seen
        }
        val profiles = ids(value.profiles.map { it.id }, SharedMessage.Profile())
        value.profiles.forEachIndexed { index, profile ->
            val label = SharedMessage.ProfileDetail(index + 1)
            checkBackup(profile.name.isNotBlank() && profile.name.length <= 200, SharedMessage.InvalidName(label))
            checkBackup(profile.avatar.size <= 16 * 1024 * 1024, SharedMessage.AvatarExceeds16Mib(label))
            checkBackup(Server.entries.any { it.name.equals(profile.server, true) }, SharedMessage.UnsupportedServer(label))
        }
        ids(value.playRecords.map { it.id }, SharedMessage.PlayHistoryDetail())
        val collections = ids(value.collections.map { it.id }, SharedMessage.Collections())
        ids(value.collectionItems.map { it.id }, SharedMessage.CollectionItem())
        value.collectionItems.forEachIndexed { index, item ->
            checkBackup(item.collectionId in collections && item.songId.isNotEmpty(),
                SharedMessage.CollectionItemHasNoCollectionOrSong(index + 1))
        }
        fun validate(score: BackupScore, label: String) {
            checkBackup(score.profileId in profiles, SharedMessage.ProfileNotFound(label))
            checkBackup(score.chartKey.isNotBlank() && score.chartKey.length <= 1024, SharedMessage.InvalidChartKey(label))
            checkBackup(score.score in 0..1010000 && score.achievement in 0.0..101.0 && score.dxScore >= 0,
                SharedMessage.ScoreOutOfRange(label))
            checkBackup(score.constant == 0.0 || score.constant in 1.0..20.0, SharedMessage.InvalidChartConstant(label))
        }
        value.scores.forEachIndexed { i, score -> validate(score, SharedMessage.BestScore(i + 1)) }
        value.playRecords.forEachIndexed { i, row -> validate(row.result, SharedMessage.PlayDetail(i + 1)) }
        return value
    }

    private fun partitions(data: BufferedSource, rawSize: Long): Map<Game, Int> {
        checkBackup(rawSize >= 12 && data.readInt() == RHY1, SharedMessage.InvalidRhymesBackupHeader())
        val mai = data.readInt()
        val chuni = data.readInt()
        checkBackup(mai >= 0 && chuni >= 0 && 12L + mai + chuni == rawSize && rawSize > 12,
            SharedMessage.InvalidRhymesBackupPartitionSize())
        return buildMap {
            if (mai > 0) put(Game.MAIMAI, mai)
            if (chuni > 0) put(Game.CHUNITHM, chuni)
        }
    }

    internal fun gamesInHeader(prefix: ByteArray, rawSize: Long): Set<Game> =
        GzipSource(Buffer().write(prefix)).buffer().use { partitions(it, rawSize).keys }

    fun decode(bytes: ByteArray, backup: CloudBackup): List<BackupSnapshot> {
        checkBackup(bytes.size.toLong() == backup.size && backup.uncompressedSize in 1..MAX_RAW.toLong(), SharedMessage.InvalidBackupSize())
        val raw = try {
            gzipBackup(bytes, false)
        } catch (e: Exception) {
            throw BackupImportError(SharedMessage.CannotDecompressBackupCheckFileIntegrity(), e)
        }
        checkBackup(raw.size.toLong() == backup.uncompressedSize, SharedMessage.UnpackedSizeDiffersFromTheCloudRecord())
        if (backup.game != "rhymes") {
            val part = parse(raw, backup.game)
            checkBackup(part.profiles.size == backup.profileCount, SharedMessage.ProfileCountDiffersFromTheCloudRecord())
            return listOf(part)
        }
        val data = Buffer().write(raw)
        return partitions(data, data.size).map { (game, size) ->
            parse(data.readByteArray(size.toLong()), game.backupName)
        }.also { checkBackup(it.isNotEmpty() && it.sumOf { part -> part.profiles.size } == backup.profileCount, SharedMessage.ProfileCountDiffersFromTheCloudRecord()) }
    }

    fun encode(library: Library, avatars: Map<String, ByteArray>, transferred: Set<String> = emptySet(),
               bindings: Map<String, ByteArray> = emptyMap(), preferences: BackupPreferences? = null): ByteArray {
        require(library.active != null)
        fun part(game: Game): ByteArray {
            val profiles = library.profiles.filter { it.game == game }
            if (profiles.isEmpty()) return byteArrayOf()
            val wireIds = profiles.associate { it.id to (it.sourceId ?: it.id) }
            require(wireIds.values.distinct().size == profiles.size)
            val active = library.active?.takeIf { it.game == game } ?: profiles.first()
            val entries = library.plays.filter { it.profileId in wireIds }
            val records = entries.filterNot { it.bestOnly }.map {
                BackupPlayRecord(it.recordId ?: Uuid.random().toString(), it.export(wireIds.getValue(it.profileId), game))
            }
            val best = entries.groupBy { it.profileId to it.chart }.values.mapNotNull { list ->
                val play = list.chartSummary() ?: return@mapNotNull null
                play.export(wireIds.getValue(play.profileId), game)
            }
            val snapshot = BackupSnapshot(MAGIC, 1, game.backupName, Clock.System.now().toEpochMilliseconds(), "1.0",
                profiles = profiles.map {
                    BackupProfile(id = wireIds.getValue(it.id), name = it.name, server = it.server.name.lowercase(),
                        title = it.title, trophyId = it.trophyId, previewAppearance = it.previewAppearance,
                        showJapaneseVersions = it.showJapaneseVersions, showJapaneseDates = it.showJapaneseDates,
                        plate = if (game == Game.MAIMAI) it.title else "", gameVersion = it.gameVersion.orEmpty(),
                        active = it == active, createdAt = it.createdAt, avatar = avatars[it.id] ?: byteArrayOf(),
                        avatarUrl = if (game == Game.MAIMAI) MaiPresetAvatar.fromFile(it.avatarFile)?.let(MaiPresetAvatar::url).orEmpty() else "",
                        sgwcmaidBinding = bindings[it.id] ?: byteArrayOf(),
                        b35Count = game.oldSlots, b15Count = game.newSlots)
                }, scores = best, playRecords = records, collections = library.collections[game].orEmpty(),
                collectionItems = library.collectionItems[game].orEmpty(),
                favoriteSongIds = library.favorites[game].orEmpty().toList(),
                settings = listOfNotNull(
                    if (library.active?.game == game) preferences?.setting() else null,
                    if (game == Game.MAIMAI) BackupSetting(BINDINGS_KEY, "bool", boolValue = true) else null,
                    BackupSetting("rhymes.active", "bool", boolValue = library.active?.game == game),
                    // Repeat the complete set even when one game has no remaining profiles.
                    BackupSetting(TRANSFER_KEY, "strings", stringValues = Game.entries.map { it.backupName }.filter { it in transferred }),
                ))
            return ProtoBuf.encodeToByteArray(snapshot)
        }
        val mai = part(Game.MAIMAI)
        val chuni = part(Game.CHUNITHM)
        checkBackup(12L + mai.size + chuni.size <= 16 * 1024 * 1024, SharedMessage.BackupExceedsThe16MibUncompressedLimit())
        return Buffer().writeInt(RHY1).writeInt(mai.size).writeInt(chuni.size).write(mai).write(chuni).readByteArray()
    }
}

val ResultValue.pointsValue get() = when (this) {
    is ResultValue.Mai -> achievement
    is ResultValue.Chuni -> score.toDouble()
}

fun CatalogChart.key(song: String, game: Game): String = if (game == Game.MAIMAI)
    "${song.length}:$song|${type.lowercase()}|${difficulty.lowercase()}" else "$song:$type:$difficulty"

private fun Play.export(owner: String, game: Game): BackupScore {
    val rawDifficulty = when (difficulty) {
        "BAS" -> "basic"; "ADV" -> "advanced"; "EXP" -> "expert"; "MAS" -> "master"
        "ULT" -> "ultima"; "Re:M" -> "remaster"; else -> difficulty
    }
    val id = songId ?: "manual:$title"
    val key = chartKey ?: CatalogChart(if (chartType == "DX") "dx" else "std", rawDifficulty, constant).key(id, game)
    val mai = result as? ResultValue.Mai
    val fc = if (mai != null) combo.orEmpty().lowercase().replace("+", "p") else when (combo) {
        "FC" -> "fullcombo"; "AJ" -> "alljustice"; "AJC" -> "alljusticecritical"; else -> combo.orEmpty()
    }
    val fs = when (sync) {
        "彩 FC" -> "fullchain3"; "金 FC" -> "fullchain2"; "铂 FC" -> "fullchain"
        "FDX" -> "fsd"; "FDX+" -> "fsdp"
        else -> sync.orEmpty().lowercase().replace("+", "p")
    }
    return BackupScore(owner, key, mai?.achievement ?: 0.0, result.rank.name, dxScore ?: 0, fc,
        fs, playedAt, (result as? ResultValue.Chuni)?.score ?: 0, clear.orEmpty().lowercase(), id,
        playCount ?: 0, title, constant, isNew, mai?.circleAp == true, difficulty, chartType, historyOnly)
}

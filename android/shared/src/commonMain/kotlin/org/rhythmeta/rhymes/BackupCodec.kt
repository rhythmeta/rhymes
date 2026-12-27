@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
package org.rhythmeta.rhymes

import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import okio.ByteString.Companion.toByteString
import kotlin.time.Clock
import kotlin.uuid.Uuid

expect fun gzipBackup(bytes: ByteArray, compress: Boolean): ByteArray
expect fun secureRandomBytes(count: Int): ByteArray

val Game.backupName get() = if (this == Game.MAIMAI) "maimaid" else "chunithmd"

class BackupImportError(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun checkBackup(valid: Boolean, message: String) {
    if (!valid) throw BackupImportError(message)
}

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
            throw BackupImportError("$game 备份格式无法解析（Protobuf）。", e)
        }
        checkBackup(value.game == game && value.magic == MAGIC && value.formatVersion == 1,
            "$game 备份标识或版本不匹配。")
        checkBackup(value.profiles.size in 1..10000 && value.profiles.count { it.active } == 1,
            "$game 备份必须包含且仅包含一个当前档案。")
        fun ids(values: List<String>, kind: String): Set<String> {
            val seen = mutableSetOf<String>()
            values.forEachIndexed { index, id ->
                checkBackup(id.isNotBlank() && id.length <= 128 && seen.add(id),
                    "$kind 第 ${index + 1} 项的 ID 无效或重复。")
            }
            return seen
        }
        val profiles = ids(value.profiles.map { it.id }, "档案")
        value.profiles.forEachIndexed { index, profile ->
            val label = "第 ${index + 1} 个档案"
            checkBackup(profile.name.isNotBlank() && profile.name.length <= 200, "$label 名称无效。")
            checkBackup(profile.avatar.size <= 16 * 1024 * 1024, "$label 头像超过 16 MiB。")
            checkBackup(Server.entries.any { it.name.equals(profile.server, true) }, "$label 服务器不受支持。")
        }
        ids(value.playRecords.map { it.id }, "游玩记录")
        val collections = ids(value.collections.map { it.id }, "收藏夹")
        ids(value.collectionItems.map { it.id }, "收藏")
        value.collectionItems.forEachIndexed { index, item ->
            checkBackup(item.collectionId in collections && item.songId.isNotEmpty(),
                "第 ${index + 1} 条收藏缺少对应的收藏夹或歌曲 ID。")
        }
        fun validate(score: BackupScore, label: String) {
            checkBackup(score.profileId in profiles, "$label 找不到所属档案。")
            checkBackup(score.chartKey.isNotBlank() && score.chartKey.length <= 1024, "$label 谱面键无效。")
            checkBackup(score.score in 0..1010000 && score.achievement in 0.0..101.0 && score.dxScore >= 0,
                "$label 成绩超出范围。")
            checkBackup(score.constant == 0.0 || score.constant in 1.0..20.0, "$label 谱面定数无效。")
        }
        value.scores.forEachIndexed { i, score -> validate(score, "第 ${i + 1} 条最佳成绩") }
        value.playRecords.forEachIndexed { i, row -> validate(row.result, "第 ${i + 1} 条游玩记录") }
        return value
    }

    fun decode(bytes: ByteArray, backup: CloudBackup): List<BackupSnapshot> {
        checkBackup(bytes.size.toLong() == backup.size && backup.uncompressedSize in 1..MAX_RAW.toLong(), "备份大小无效。")
        val raw = try {
            gzipBackup(bytes, false)
        } catch (e: Exception) {
            throw BackupImportError("无法解压备份，请检查备份文件是否完整。", e)
        }
        checkBackup(raw.size.toLong() == backup.uncompressedSize, "解压后的备份大小与云端记录不符。")
        if (backup.game != "rhymes") {
            val part = parse(raw, backup.game)
            checkBackup(part.profiles.size == backup.profileCount, "备份档案数量与云端记录不符。")
            return listOf(part)
        }
        val data = Buffer().write(raw)
        checkBackup(data.size >= 12 && data.readInt() == RHY1, "rhymes 备份文件头无效。")
        val mai = data.readInt()
        val chuni = data.readInt()
        checkBackup(mai >= 0 && chuni >= 0 && mai.toLong() + chuni == data.size, "rhymes 备份分区大小无效。")
        return buildList {
            if (mai > 0) add(parse(data.readByteArray(mai.toLong()), "maimaid"))
            if (chuni > 0) add(parse(data.readByteArray(chuni.toLong()), "chunithmd"))
        }.also { checkBackup(it.isNotEmpty() && it.sumOf { part -> part.profiles.size } == backup.profileCount, "备份档案数量与云端记录不符。") }
    }

    fun encode(library: Library, avatars: Map<String, ByteArray>): ByteArray {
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
            val best = entries.groupBy { it.profileId to it.chart }.values.map { list ->
                val play = requireNotNull(list.chartSummary())
                play.export(wireIds.getValue(play.profileId), game)
            }
            val snapshot = BackupSnapshot(MAGIC, 1, game.backupName, Clock.System.now().toEpochMilliseconds(), "1.0",
                profiles = profiles.map {
                    BackupProfile(id = wireIds.getValue(it.id), name = it.name, server = it.server.name.lowercase(),
                        title = it.title, plate = if (game == Game.MAIMAI) it.title else "", gameVersion = it.gameVersion.orEmpty(),
                        active = it == active, createdAt = it.createdAt, avatar = avatars[it.id] ?: byteArrayOf(),
                        b35Count = game.oldSlots, b15Count = game.newSlots)
                }, scores = best, playRecords = records, collections = library.collections[game].orEmpty(),
                collectionItems = library.collectionItems[game].orEmpty(),
                favoriteSongIds = library.favorites[game].orEmpty().toList(),
                settings = listOf(BackupSetting("rhymes.active", "bool", boolValue = library.active?.game == game)))
            return ProtoBuf.encodeToByteArray(snapshot)
        }
        val mai = part(Game.MAIMAI)
        val chuni = part(Game.CHUNITHM)
        require(12L + mai.size + chuni.size <= 16 * 1024 * 1024) { "备份超过服务端 16 MiB 解压上限" }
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
        playCount ?: 0, title, constant, isNew, mai?.circleAp == true, difficulty, chartType)
}

package org.rhythmeta.rhymes

import kotlin.uuid.Uuid

/** Prepare a complete replacement in memory. The caller commits it in one DataStore edit. */
fun Library.mergeBackup(
    snapshot: BackupSnapshot, catalog: InstalledCatalog?, avatars: Map<String, String>,
    activeVersionLabel: (Profile, VersionIndex) -> String,
): Library {
    val game = Game.entries.single { it.backupName == snapshot.game }
    val merged = profiles.toMutableList()
    val owners = snapshot.profiles.associate { remote ->
        val previous = merged.firstOrNull { it.game == game && it.sourceId == remote.id }
        val preset = if (game == Game.MAIMAI && remote.avatar.isEmpty()) {
            MaiPresetAvatar.fromUrl(remote.avatarUrl)?.let(MaiPresetAvatar::reference)
        } else null
        val collision = merged.indexOfFirst { it.game == game && it.sourceId == null && it.id == remote.id }
        if (collision >= 0) merged[collision] = merged[collision].copy(sourceId = Uuid.random().toString())
        val id = previous?.id ?: remote.id.takeUnless { key -> merged.any { it.id == key } } ?: Uuid.random().toString()
        val owner = when {
            previous == null -> Profile(id, remote.name, game, Server.valueOf(remote.server.uppercase()),
                remote.title.ifBlank { remote.plate }, remote.gameVersion.ifBlank { null }, avatars[remote.id] ?: preset,
                remote.id, remote.createdAt, remote.trophyId.takeIf { game == Game.CHUNITHM },
                remote.previewAppearance.takeIf { game == Game.CHUNITHM || game == Game.ONGEKI }, remote.showJapaneseVersions, remote.showJapaneseDates).also(merged::add)
            previous.avatarFile == null && preset != null -> previous.copy(avatarFile = preset).also {
                merged[merged.indexOf(previous)] = it
            }
            else -> previous
        }
        remote.id to owner
    }
    val indexes = owners.values.map { it.server }.distinct().associateWith { server ->
        catalog?.songs?.get(server).orEmpty().associateBy { it.id }
    }
    val latest = owners.mapValues { (_, owner) ->
        catalog?.versions?.let { index ->
            activeVersionLabel(owner, index)
        }
    }
    // Older imports used a separator instead of a length prefix. Match the entire
    // key against the catalog so separators inside song IDs stay intact.
    val legacyKeys = mutableMapOf<Server, Map<String, Pair<String, String>?>>()
    fun legacyKey(server: Server, key: String): Pair<String, String>? {
        val byKey = legacyKeys.getOrPut(server) {
            buildMap {
                for (song in indexes[server].orEmpty().values) for (chart in song.charts) {
                    val reference = song.id to chart.key(song.id, game)
                    for (separator in listOf("-", "_", "|")) {
                        val alias = listOf(song.id, chart.type, chart.difficulty).joinToString(separator).lowercase()
                        put(alias, if (containsKey(alias) && get(alias) != reference) null else reference)
                    }
                }
            }
        }
        return byKey[key.lowercase()]
    }
    fun play(score: BackupScore, recordId: String?, index: Int): Play {
        val owner = owners.getValue(score.profileId)
        val label = if (recordId == null) SharedMessage.BestScore(index + 1) else SharedMessage.PlayDetail(index + 1)
        var key = score.chartKey
        val mai = game == Game.MAIMAI
        val songId = if (mai) {
            val length = key.substringBefore(':').toIntOrNull()
            val body = key.substringAfter(':')
            if (length != null && length > 0 && body.getOrNull(length) == '|') {
                body.take(length)
            } else {
                val legacy = legacyKey(owner.server, key)
                if (legacy != null) key = legacy.second
                legacy?.first ?: score.songId
            }
        } else score.songId.ifEmpty { key.substringBeforeLast(':').substringBeforeLast(':') }
        // IDs are opaque. U+3000 is a real song ID, not an absent field.
        checkBackup(songId.isNotEmpty(), SharedMessage.CannotIdentifySongFromChartKeyUpdate(label))
        val manual = songId.startsWith("manual:") && score.title.isNotBlank()
        val song = indexes[owner.server]?.get(songId)
        val chart = song?.charts?.firstOrNull { it.key(songId, game).equals(key, true) }
        val separator = if (mai) '|' else ':'
        val raw = chart ?: CatalogChart(key.substringBeforeLast(separator).substringAfterLast(separator),
            key.substringAfterLast(separator), null)
        val result = when (game) {
            Game.MAIMAI -> ResultValue.Mai(score.achievement, score.circleAp)
            Game.CHUNITHM -> ResultValue.Chuni(score.score)
            Game.ONGEKI -> ResultValue.Ongeki(score.score, score.platinum)
        }
        val combo = when (score.fc.lowercase()) {
            "fullcombo" -> "FC"; "alljustice" -> "AJ"; "alljusticecritical" -> "AJC"
            "fcp" -> "FC+"; "app" -> "AP+"; else -> score.fc.uppercase().ifBlank { null }
        }
        val sync = when (score.fs.lowercase()) {
            "fullchain3" -> "彩 FC"; "fullchain2" -> "金 FC"; "fullchain" -> "铂 FC"
            "fsp" -> "FS+"; "fsd", "fdx" -> "FDX"; "fsdp", "fdx+" -> "FDX+"
            else -> score.fs.uppercase().ifBlank { null }
        }
        val difficulty = score.difficulty.ifBlank { raw.level() }
        checkBackup(difficulty.isNotBlank(), SharedMessage.MissingDifficulty(label))
        return Play(owner.id, song?.title ?: score.title.ifEmpty { songId },
            difficulty, score.chartType.ifBlank { raw.scoreType(game) },
            score.constant.takeIf { it > 0 } ?: chart?.constant?.takeIf { it in 1.0..20.0 } ?: 0.0,
            if (score.title.isNotEmpty()) score.isNew else song?.version != null && catalog?.versions?.badge(game, song.version) == latest[score.profileId],
            result, score.achievedAt, songId.takeUnless { manual }, score.dxScore.takeIf { it > 0 },
            combo, sync, score.clear.uppercase().ifBlank { null }, score.playCount.takeIf { it > 0 },
            recordId, key, bestOnly = recordId == null,
            historyOnly = mai && recordId != null && score.historyOnly &&
                (owner.server == Server.CN || owner.server == Server.INTL && score.cabinet),
            cabinet = mai && score.cabinet, usesImportTime = score.usesImportTime)
    }
    // maimaid stored the current best separately from the play log. Its cabinet
    // snapshot can be lower than a past play, even before the first rhymes backup.
    val legacyBest = if (game == Game.MAIMAI && snapshot.settings.none { it.key == "rhymes.active" }) {
        snapshot.scores.filter { owners[it.profileId]?.server == Server.CN }
            .mapTo(hashSetOf()) { it.profileId to it.chartKey }
    } else emptySet()
    val all = plays.toMutableList()
    val seen = plays.mapNotNullTo(hashSetOf()) { p -> p.recordId?.let { p.profileId to it } }
    for ((index, record) in snapshot.playRecords.withIndex()) {
        val entry = play(record.result, record.id, index)
        if (!seen.add(entry.profileId to record.id)) continue
        all += if ((record.result.profileId to record.result.chartKey) in legacyBest)
            entry.copy(historyOnly = true) else entry
    }
    val groups = all.filterNot { it.historyOnly }.groupBy { it.profileId to it.chart }
    val best = groups.mapValues { (_, rows) -> rows.maxWith(bestScoreOrder) }.toMutableMap()
    for ((index, score) in snapshot.scores.withIndex()) {
        val entry = play(score, null, index)
        val key = entry.profileId to entry.chart
        val previous = best[key]
        if (previous != null && bestScoreOrder.compare(previous, entry) >= 0) continue
        // The exported summary can combine lamps from several records.
        // Keep a separate best only if the history cannot reproduce it.
        if (groups[key]?.chartSummary()?.copy(recordId = null, bestOnly = true) == entry) continue
        best[key] = entry
    }
    val combined = all.filterNot { it.bestOnly } + best.values.filter { it.bestOnly }
    val active = owners.getValue(snapshot.profiles.single { it.active }.id).id
    val useActive = snapshot.settings.any { it.key == "rhymes.active" && it.boolValue }
    val folders = (collections[game].orEmpty() + snapshot.collections).distinctBy { it.id }
    val items = (collectionItems[game].orEmpty() + snapshot.collectionItems).distinctBy { it.id }
        .distinctBy { listOf(it.collectionId, it.songId, it.chartType, it.difficulty) }
    return copy(profiles = merged, activeId = if (activeId == null || useActive) active else activeId,
        plays = combined.sortedBy { it.playedAt },
        favorites = favorites + (game to (favorites[game].orEmpty() + snapshot.favoriteSongIds)),
        collections = collections + (game to folders), collectionItems = collectionItems + (game to items))
}

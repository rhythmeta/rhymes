package org.rhythmeta.rhymes.ui.community

import androidx.compose.runtime.*
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.rhythmeta.rhymes.*

internal class CommunityAliases(private val app: RhymesApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val locks = Game.entries.associateWith { Mutex() }
    private val lastSync = mutableMapOf<Game, Long>()
    var approved by mutableStateOf<Map<Game, List<CommunityAliasSyncRow>>>(emptyMap())
        private set
    var aliases by mutableStateOf<Map<Game, Map<String, List<String>>>>(emptyMap())
        private set

    // Private aliases are scoped to the signed-in account and never written to the public cache.
    private val personal = mutableStateMapOf<Pair<Game, String>, Map<String, List<String>>>()
    private val revision = mutableMapOf<Pair<Game, String>, Int>()

    @Composable
    fun searchable(game: Game, userId: String?): Map<String, List<String>> {
        val public = aliases[game].orEmpty()
        val own = userId?.let { personal[game to it] }.orEmpty()
        return remember(public, own) {
            if (own.isEmpty()) public else public + own.mapValues { (id, names) ->
                (public[id].orEmpty() + names).distinctBy(String::lowercase)
            }
        }
    }

    suspend fun refreshPersonal(game: Game, userId: String, song: String? = null): List<AliasCandidate> {
        val key = game to userId
        val before = revision[key]
        val rows = app.cloud.api.myAliases(game, song).filter { song == null || it.songIdentifier == song }
        if (app.cloud.api.session.value?.user?.id != userId || before != revision[key]) return rows
        val names = rows.filter { it.status in listOf("pool_private", "voting", "approved") }
            .groupBy({ it.songIdentifier }, { it.aliasText.trim() })
        if (song == null) personal[key] = names
        else {
            revision[key] = (before ?: 0) + 1
            personal[key] = (personal[key].orEmpty() - song) + names
        }
        return rows
    }

    fun submitted(game: Game, userId: String, song: String, alias: String) {
        val key = game to userId
        val old = personal[key].orEmpty()
        revision[key] = (revision[key] ?: 0) + 1
        personal[key] = old + (song to (old[song].orEmpty() + alias))
    }

    fun sync() {
        Game.entries.filterNot { it == Game.ONGEKI }.forEach { game ->
            scope.launch {
                try {
                    refresh(game)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // Song search remains available from the last complete snapshot.
                }
            }
        }
    }

    private suspend fun publish(game: Game, rows: List<CommunityAliasSyncRow>) {
        val names = withContext(Dispatchers.Default) { rows.groupBy({ it.songIdentifier }, { it.aliasText }) }
        approved = approved + (game to rows)
        aliases = aliases + (game to names)
    }

    suspend fun refresh(game: Game, force: Boolean = false) = locks.getValue(game).withLock {
        val file = File(app.filesDir, "community-aliases-${game.name.lowercase()}.json")
        if (game !in approved) {
            val cached = withContext(Dispatchers.IO) { readCache(file) }
            if (cached != null) {
                publish(game, cached)
                if (cached.any { it.candidateId.isNotEmpty() }) lastSync[game] = file.lastModified()
            }
        }
        if (!force && System.currentTimeMillis() - (lastSync[game] ?: 0L) in 0 until 600_000L) return@withLock
        val rows = withContext(Dispatchers.IO) { app.cloud.api.approvedAliases(game) }
        publish(game, rows)
        lastSync[game] = System.currentTimeMillis()
        withContext(Dispatchers.IO) { writeCache(file, rows) }
    }

    private fun readCache(file: File) = runCatching {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val header = input.readInt()
            buildList {
                if (header == -1) {
                    repeat(input.readInt()) {
                        add(CommunityAliasSyncRow(input.readUTF(), input.readUTF(),
                            candidateId = input.readUTF(), approvedAt = input.readUTF().ifEmpty { null }))
                    }
                } else {
                    // Old search caches contained only song IDs and alias strings.
                    repeat(header) {
                        val song = input.readUTF()
                        repeat(input.readInt()) { add(CommunityAliasSyncRow(song, input.readUTF())) }
                    }
                }
            }
        }
    }.getOrNull()

    private fun writeCache(file: File, rows: List<CommunityAliasSyncRow>) {
        val temporary = File(file.parentFile, "${file.name}.tmp")
        try {
            DataOutputStream(temporary.outputStream().buffered()).use { output ->
                output.writeInt(-1)
                output.writeInt(rows.size)
                rows.forEach {
                    output.writeUTF(it.songIdentifier)
                    output.writeUTF(it.aliasText)
                    output.writeUTF(it.candidateId)
                    output.writeUTF(it.approvedAt.orEmpty())
                }
            }
            check(temporary.renameTo(file))
        } finally {
            temporary.delete()
        }
    }
}

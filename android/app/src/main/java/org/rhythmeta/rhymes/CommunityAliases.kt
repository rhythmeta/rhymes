package org.rhythmeta.rhymes

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

internal class CommunityAliases(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val api by lazy { RhythmetaClient(AndroidSecretStore(appContext)) }
    private var lastSync = 0L
    private var syncing = false
    var aliases by mutableStateOf<Map<Game, Map<String, List<String>>>>(emptyMap())
        private set

    fun sync(force: Boolean = false) {
        if (syncing) return
        if (!force && lastSync != 0L && System.currentTimeMillis() - lastSync < SyncIntervalMillis) return
        syncing = true
        scope.launch {
            try {
                if (aliases.isEmpty()) {
                    val cached = withContext(Dispatchers.IO) { readCache() }
                    if (cached.isNotEmpty()) {
                        aliases = cached
                        lastSync = cached.keys.maxOfOrNull { cacheFile(it).lastModified() } ?: 0L
                    }
                }
                if (!force && lastSync != 0L && System.currentTimeMillis() - lastSync < SyncIntervalMillis) return@launch
                val fresh = withContext(Dispatchers.IO) {
                    listOf("maimaid" to Game.MAIMAI, "chunithmd" to Game.CHUNITHM)
                        .associate { (game, id) -> id to api.communityAliases(game) }
                }
                aliases = fresh
                lastSync = System.currentTimeMillis()
                withContext(Dispatchers.IO) { writeCache(fresh) }
            } catch (_: Exception) {
                // Keep cached aliases when the public sync is unreachable.
            } finally {
                syncing = false
            }
        }
    }

    private fun cacheFile(game: Game) = File(appContext.filesDir, "community-aliases-${game.name.lowercase()}.json")

    private fun readCache(): Map<Game, Map<String, List<String>>> = buildMap {
        Game.entries.forEach { game ->
            val data = runCatching {
                DataInputStream(cacheFile(game).inputStream().buffered()).use { input ->
                    buildMap {
                        repeat(input.readInt()) {
                            val song = input.readUTF()
                            put(song, List(input.readInt()) { input.readUTF() })
                        }
                    }
                }
            }.getOrNull()
            if (!data.isNullOrEmpty()) put(game, data)
        }
    }

    private fun writeCache(data: Map<Game, Map<String, List<String>>>) {
        data.forEach { (game, aliases) ->
            runCatching {
                val file = cacheFile(game)
                val temporary = File(file.parentFile, "${file.name}.tmp")
                DataOutputStream(temporary.outputStream().buffered()).use { output ->
                    output.writeInt(aliases.size)
                    aliases.forEach { (song, names) ->
                        output.writeUTF(song)
                        output.writeInt(names.size)
                        names.forEach(output::writeUTF)
                    }
                }
                check(temporary.renameTo(file))
            }
        }
    }

    private companion object {
        const val SyncIntervalMillis = 10 * 60 * 1000L
    }
}

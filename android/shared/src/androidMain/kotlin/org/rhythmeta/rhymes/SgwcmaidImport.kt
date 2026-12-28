package org.rhythmeta.rhymes

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

class DirectImportException(val code: String) : Exception(code)

@Serializable
private class BoundPlayer(val userId: Long, val name: String)

class SgwcmaidImport(context: Context, private val secrets: RhythmetaSecretStore, config: String) {
    private val json = Json { ignoreUnknownKeys = true }
    private val store = SgwcmaidKeychipStore(context)
    private val assets = context.applicationContext.assets
    private inline fun <reified T> load(name: String, fallback: T): T = runCatching {
        assets.open(name).bufferedReader().use { json.decodeFromString<T>(it.readText()) }
    }.getOrDefault(fallback)
    private val regions by lazy { load("keychips.json", SgwcmaidKeychipCatalog()) }
    private val client by lazy {
        val deployment = runCatching { json.decodeFromString<SgwcmaidConfig>(config) }.getOrDefault(SgwcmaidConfig())
        ChimeGetUserDataClient(json, deployment, regions, store)
    }
    suspend fun provinces() = withContext(Dispatchers.IO) { regions.provinces }
    var province: Int?
        get() = store.selectedProvinceId()
        set(value) = store.setSelectedProvinceId(value)

    private fun key(id: String) = "sgwcmaid.binding.$id"
    private fun binding(id: String) = secrets.read(key(id)).value?.let {
        runCatching { json.decodeFromString<BoundPlayer>(it) }.getOrNull()
    }
    suspend fun playerName(id: String) = withContext(Dispatchers.IO) { binding(id)?.name }
    suspend fun unbind(id: String) = withContext(Dispatchers.IO) { secrets.write(key(id), null) }

    suspend fun fetch(profile: Profile, catalog: InstalledCatalog, version: String, code: String?) =
        withContext(Dispatchers.IO) {
            require(profile.game == Game.MAIMAI && profile.server == Server.CN)
            val fetched = if (code == null) {
                val player = binding(profile.id) ?: throw DirectImportException("sgwcmaid_binding_invalid")
                client.fetchMusicByUserId(player.userId)
            } else client.fetchMusic(code)
            if (fetched.userId > 0) {
                secrets.write(key(profile.id), json.encodeToString(BoundPlayer(fetched.userId, fetched.playerName)))
            }
            val songs = catalog.songs.getValue(Server.CN)
            val charts = songs.flatMap { song -> song.charts.map { song to it } }
                .groupBy { (song, chart) -> chart.providerId ?: song.id.toIntOrNull() }
            val rows = fetched.music.filterIsInstance<JsonObject>().flatMap {
                (it["userMusicDetailList"] as? JsonArray).orEmpty()
            }
            val now = System.currentTimeMillis()
            val scores = rows.mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                fun int(field: String) = (row[field] as? JsonPrimitive)?.intOrNull
                val id = int("musicId") ?: return@mapNotNull null
                val level = listOf("BAS", "ADV", "EXP", "MAS", "Re:M").getOrNull(int("level") ?: -1)
                    ?: return@mapNotNull null
                val type = if (id < 10000) "标准" else "DX"
                val (song, chart) = charts[id]?.singleOrNull { (_, sheet) ->
                    sheet.level() == level && sheet.scoreType(Game.MAIMAI) == type
                } ?: return@mapNotNull null
                val value = (row["achievement"] as? JsonPrimitive)?.doubleOrNull
                    ?.takeIf { it in 0.0..1010000.0 } ?: return@mapNotNull null
                val dx = int("deluxscoreMax") ?: return@mapNotNull null
                val total = chart.notes?.total ?: 0
                if (dx < 0 || total > 0 && dx > 3 * total) return@mapNotNull null
                val combo = listOf(null, "FC", "FC+", "AP", "AP+").getOrNull(int("comboStatus") ?: 0)
                val sync = listOf(null, "SYNC", "FS+", "FDX", "FDX+", "SYNC").getOrNull(int("syncStatus") ?: 0)
                Play(profile.id, song.title, level, type, chart.constant?.takeIf { it in 1.0..20.0 } ?: 0.0,
                    song.version?.let { catalog.versions.badge(profile.game, it) } == version,
                    ResultValue.Mai(value / 10000.0, combo == "AP" || combo == "AP+"), now,
                    song.id, dx.takeIf { it > 0 }, combo, sync, playCount = int("playCount")?.takeIf { it > 0 },
                    chartKey = chart.key(song.id, profile.game), bestOnly = true)
            }
            SgwcmaidBatch(profile, rows.size, scores, code == null)
        }
}

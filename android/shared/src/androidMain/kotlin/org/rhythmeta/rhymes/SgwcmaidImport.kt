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
            val rows = fetched.music.filterIsInstance<JsonObject>().flatMap {
                (it["userMusicDetailList"] as? JsonArray).orEmpty()
            }
            val scores = decodeMaiScores(rows, profile, catalog, version)
            MaiCabinetBatch(profile, rows.size, scores, code == null)
        }
}

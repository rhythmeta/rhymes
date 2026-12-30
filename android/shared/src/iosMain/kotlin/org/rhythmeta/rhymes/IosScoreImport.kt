package org.rhythmeta.rhymes

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import platform.Foundation.NSString
import platform.Foundation.precomposedStringWithCompatibilityMapping

class IosScoreMerge(val data: Library, val summary: ImportSummary, val ratings: Int = 0)

class IosScoreImport(source: ScoreSource, secrets: RhythmetaSecretStore) {
    private val api = ScoreImport(source, secrets)
    private var active: Job? = null

    @Throws(Exception::class)
    fun connected() = api.connected()

    @Throws(Exception::class)
    suspend fun authorizationPage() = api.pendingUrl() ?: api.beginSnow()

    @Throws(Exception::class)
    suspend fun disconnect() = api.disconnect()

    fun cancel() { active?.cancel() }

    // Swift task cancellation alone doesn't stop a Kotlin device-code poll.
    @Throws(Exception::class)
    suspend fun download(profile: Profile, catalog: InstalledCatalog, version: String, code: String?,
                         device: (String, String) -> Unit, fetching: () -> Unit): ScoreBatch = withContext(Dispatchers.Main) {
        check(active == null)
        active = currentCoroutineContext().job
        try {
            if (!api.connected()) {
                if (api.source == ScoreSource.FISH) api.authorizeFish(device)
                else api.exchange(code.orEmpty())
            }
            ensureActive()
            fetching()
            withContext(Dispatchers.Default) { api.fetch(profile, catalog, version) }
        } finally {
            active = null
        }
    }
}

object IosScoreBatches {
    @Throws(Exception::class)
    suspend fun archive(json: String, profile: Profile, catalog: InstalledCatalog, version: String): ScoreBatch =
        withContext(Dispatchers.Default) {
            val archive = try {
                archiveJson.decodeFromString<ChuniArchive>(json.removePrefix("\uFEFF"))
            } catch (_: IllegalArgumentException) {
                throw InvalidChuniArchive()
            }
            archive.batch(profile, catalog, version)
        }

    @Throws(Exception::class)
    suspend fun sgwcmaid(json: String, profile: Profile, catalog: InstalledCatalog, version: String,
                        quick: Boolean): MaiCabinetBatch = withContext(Dispatchers.Default) {
        require(profile.game == Game.MAIMAI && profile.server == Server.CN)
        maiCabinetBatch(json, profile, catalog, version, quick)
    }

    @Throws(Exception::class)
    suspend fun sdga(json: String, profile: Profile, catalog: InstalledCatalog, version: String): MaiCabinetBatch =
        withContext(Dispatchers.Default) {
            require(profile.game == Game.MAIMAI && profile.server == Server.INTL)
            maiCabinetBatch(json, profile, catalog, version, rival = false)
        }

    private fun maiCabinetBatch(
        json: String, profile: Profile, catalog: InstalledCatalog, version: String, rival: Boolean,
    ): MaiCabinetBatch {
        val rows = Json.parseToJsonElement(json).jsonArray.filterIsInstance<JsonObject>().flatMap {
            (it["userMusicDetailList"] as? JsonArray).orEmpty()
        }
        return MaiCabinetBatch(profile, rows.size, decodeMaiScores(rows, profile, catalog, version), rival)
    }

    @Throws(Exception::class)
    suspend fun mergeCabinet(batch: MaiCabinetBatch, data: Library): IosScoreMerge = withContext(Dispatchers.Default) {
        val (next, summary) = batch.merge(data)
        IosScoreMerge(next, summary)
    }

    @Throws(Exception::class)
    suspend fun merge(batch: ScoreBatch, data: Library): IosScoreMerge = withContext(Dispatchers.Default) {
        val (next, summary) = batch.merge(data)
        IosScoreMerge(next, summary)
    }

    @Throws(Exception::class)
    suspend fun mergeOtogame(batch: OtogameBatch, data: Library): IosScoreMerge = withContext(Dispatchers.Default) {
        val (next, summary, ratings) = batch.merge(data)
        IosScoreMerge(next, summary, ratings)
    }

    @Throws(Exception::class)
    suspend fun astro(json: String, profile: Profile, catalog: InstalledCatalog, version: String): ScoreBatch =
        withContext(Dispatchers.Default) {
            val root = Json.parseToJsonElement(json).jsonObject
            require(root["version"]?.jsonPrimitive?.intOrNull in setOf(3, 4)) { "cache_version" }
            astroDxBatch(root, profile, catalog, version, ::nfkc)
        }

    @Throws(Exception::class)
    suspend fun otogame(pages: List<String>, rating: String?, profile: Profile, catalog: InstalledCatalog,
                         version: String): OtogameBatch = withContext(Dispatchers.Default) {
        require(pages.size in 1..4)
        otogameBatch(profile, catalog, version, ::nfkc, { _, _ -> }) { path ->
            val raw = if (path == "rating") checkNotNull(rating) else pages[path.substringAfter("page=").toInt() - 1]
            Json.parseToJsonElement(raw).jsonObject
        }
    }

    @Suppress("CAST_NEVER_SUCCEEDS")
    private fun nfkc(value: String) = (value as NSString).precomposedStringWithCompatibilityMapping
}

package org.rhythmeta.rhymes

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The card credential a profile last imported with, kept encrypted on this device. */
@Serializable
data class SdgaSavedCredential(
    val card: String,
    val extra: String = "",
    val playerName: String = "",
) {
    /** Display form that keeps the head and tail only. */
    val masked: String
        get() = if (card.length <= 8) card else card.take(4) + "…" + card.takeLast(4)
}

/**
 * Imports international-server (`SDGA`) scores from a card credential.
 *
 * The pipeline is: credential → AiMeDB (card → account) → title-server login → paginated
 * `GetUserMusicApi` → the shared maimai score decoder. The response is the same
 * `userMusicList[].userMusicDetailList[]` shape the China cabinet returns, so decoding and
 * applying are region-independent.
 *
 * Unlike the China flow there is no one-time QR code: the credential can be resolved
 * again, which makes a cabinet retry safe while the account lookup is the only thing
 * repeating.
 */
class SdgaImport(context: Context, private val secrets: RhythmetaSecretStore, config: String) {
    private val json = Json { ignoreUnknownKeys = true }
    private val deployment = runCatching { json.decodeFromString<SdgaConfig>(config) }
        .getOrDefault(SdgaConfig())
    private val places = SdgaPlacesCatalogLoader.load(context)
    private val store = SdgaPlaceStore(context)

    val isConfigured: Boolean get() = deployment.isComplete

    /** Country/territory codes in a stable order, for the picker. */
    val countries: List<String> get() = places.countries

    /** `null` means automatic: rotate through the whole catalog. */
    var country: String?
        get() = store.country()
        set(value) { store.setCountry(value) }

    /** `null` means every arcade of the selected country. */
    var placeId: Int?
        get() = store.placeId()
        set(value) { store.setPlaceId(value) }

    fun places(country: String?): List<SdgaPlace> =
        places.placesIn(country).sortedBy { it.displayName }

    /** Selecting a country drops an arcade from the previous country. */
    fun selectCountry(country: String?) {
        store.setCountry(country)
        store.setPlaceId(null)
    }

    fun selectPlace(placeId: Int?) {
        store.setPlaceId(placeId)
    }

    fun credentialKind(raw: String): SdgaCredentialKind? = when (SdgaCredentialParser.parse(raw)) {
        is SdgaCredential.Idm -> SdgaCredentialKind.IDM
        is SdgaCredential.AccessCode -> SdgaCredentialKind.ACCESS_CODE
        null -> null
    }

    fun savedCredential(profileId: String): SdgaSavedCredential? {
        val payload = runCatching { secrets.read(key(profileId)).value }.getOrNull() ?: return null
        return runCatching { json.decodeFromString<SdgaSavedCredential>(payload) }
            .getOrNull()
            ?.takeIf { it.card.isNotBlank() }
    }

    fun forgetCredential(profileId: String) {
        runCatching { secrets.write(key(profileId), null) }
    }

    suspend fun fetch(
        profile: Profile, catalog: InstalledCatalog, version: String,
        credential: String, extra: String,
    ): MaiCabinetBatch = withContext(Dispatchers.IO) {
        require(profile.game == Game.MAIMAI && profile.server == Server.INTL)
        val raw = requestValue(credential, extra) ?: throw DirectImportException("sdga_invalid_credential")
        perform(profile, catalog, version, raw)
    }

    /** One-tap re-import with the credential remembered from the last success. */
    suspend fun fetchSaved(
        profile: Profile, catalog: InstalledCatalog, version: String,
    ): MaiCabinetBatch = withContext(Dispatchers.IO) {
        require(profile.game == Game.MAIMAI && profile.server == Server.INTL)
        val saved = savedCredential(profile.id) ?: throw DirectImportException("sdga_no_saved_credential")
        val raw = if (saved.extra.isBlank()) saved.card else "${saved.card} ${saved.extra}"
        perform(profile, catalog, version, raw)
    }

    private suspend fun perform(
        profile: Profile, catalog: InstalledCatalog, version: String, rawCredential: String,
    ): MaiCabinetBatch {
        if (!deployment.isComplete) throw DirectImportException("sdga_not_configured")
        val credential = SdgaCredentialParser.parse(rawCredential)
            ?: throw DirectImportException("sdga_invalid_credential")
        // Validate the PMm before opening a socket so a malformed credential cannot
        // consume a cabinet attempt.
        if (credential is SdgaCredential.Idm) SdgaCredentialParser.pmmFor(credential)

        val fallback = if (deployment.keychip.isNotBlank() && deployment.placeId > 0 && deployment.regionId > 0) {
            SdgaCabinet(
                keychip = deployment.keychip.filter { it.isLetterOrDigit() },
                placeId = deployment.placeId,
                regionId = deployment.regionId,
            )
        } else {
            null
        }
        val attempts = SdgaCabinetSelector.plan(
            catalog = places,
            country = store.country(),
            placeId = store.placeId(),
            cursor = store.cursor(),
            fallback = fallback,
        )
        if (attempts.isEmpty()) throw DirectImportException("sdga_no_cabinet")

        val aime = AimeDbClient(
            host = deployment.aimeHost,
            port = deployment.aimePort,
            commonKey = deployment.commonKey,
            gameId = deployment.gameId,
        )
        val game = SdgaGameClient(deployment, json)
        var attempted = 0
        var loginRejections = 0
        var lastError: DirectImportException? = null
        for (cabinet in attempts) {
            currentCoroutineContext().ensureActive()
            attempted++
            // Some catalogued keychips are no longer answered by the server. That is
            // transport-shaped, so try the next cabinet instead of failing outright,
            // but keep it short: every dead keychip costs one timeout.
            val account = try {
                aime.resolve(credential, cabinet)
            } catch (error: DirectImportException) {
                val transport = error.code == "sdga_network" || error.code == "sdga_no_response"
                if (!transport || attempted >= TRANSPORT_ATTEMPT_LIMIT) throw error
                lastError = error
                continue
            }
            store.advanceCursor(attempted)
            val fetched = try {
                game.loginAndFetchMusic(account, cabinet)
            } catch (error: DirectImportException) {
                // A rejected login can be a cabinet-side problem (a blocked clientId), so
                // try exactly one more cabinet — but never loop on the player's account,
                // which each rejected login counts against.
                val retryable = error.code.startsWith("game_login_") && loginRejections == 0
                if (!retryable) throw error
                loginRejections++
                lastError = error
                continue
            }
            val rows = fetched.music.filterIsInstance<JsonObject>().flatMap {
                (it["userMusicDetailList"] as? JsonArray).orEmpty()
            }
            val scores = decodeMaiScores(rows, profile, catalog, version)
            rememberCredential(profile.id, rawCredential, fetched.playerName)
            return MaiCabinetBatch(profile, rows.size, scores, rival = false)
        }
        throw lastError ?: DirectImportException("sdga_no_cabinet")
    }

    /**
     * Joins the two input fields into the `IDm [PMm]` / `AccessCode [M1 UID]` form the
     * protocol expects. A pasted combined value in the first field is passed through.
     */
    private fun requestValue(card: String, extra: String): String? {
        val trimmedCard = card.trim()
        val trimmedExtra = extra.trim()
        if (trimmedCard.isEmpty()) return null
        if (trimmedCard.contains(' ')) return trimmedCard
        return if (trimmedExtra.isEmpty()) trimmedCard else "$trimmedCard $trimmedExtra"
    }

    /** Stores the credential only after a successful import, never on a failed attempt. */
    private fun rememberCredential(profileId: String, raw: String, playerName: String) {
        val parts = raw.trim().split(WHITESPACE, limit = 2)
        val card = parts.firstOrNull()?.takeIf { it.isNotBlank() } ?: return
        val saved = SdgaSavedCredential(card, parts.getOrElse(1) { "" }.trim(), playerName)
        runCatching { secrets.write(key(profileId), json.encodeToString(saved)) }
    }

    private fun key(id: String) = "sdga.credential.$id"

    private companion object {
        val WHITESPACE = Regex("\\s+")

        /** Cabinets tried when the server does not answer at all. */
        const val TRANSPORT_ATTEMPT_LIMIT = 2
    }
}

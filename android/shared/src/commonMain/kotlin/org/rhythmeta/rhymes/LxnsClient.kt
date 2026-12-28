package org.rhythmeta.rhymes

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.*
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import kotlin.time.Clock

class LxnsException(val code: String) : Exception(code)

@Serializable
private class LxnsPending(val verifier: String, val state: String, val createdAt: Long)

/** Public native client: PKCE S256, OOB code entry, and app-wide encrypted credentials. */
class LxnsClient(
    private val secrets: RhythmetaSecretStore,
    private val client: HttpClient = HttpClient {
        followRedirects = false
        install(HttpTimeout) { requestTimeoutMillis = 30_000 }
    },
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    fun isConnected() = !secrets.read(tokenKey).value.isNullOrBlank()
    fun authorizationUrl(): String? = pending()?.let(::url)

    suspend fun beginAuthorization(): String = mutex.withLock {
        val pending = LxnsPending(randomToken(), randomToken(), clock())
        secrets.write(pendingKey, json.encodeToString(pending))
        url(pending)
    }

    suspend fun disconnect() = mutex.withLock {
        secrets.write(tokenKey, null)
        secrets.write(pendingKey, null)
    }

    suspend fun exchange(code: String) = mutex.withLock {
        val pending = pending() ?: throw LxnsException("missing_pkce")
        val normalizedCode = code.trim()
        if (normalizedCode.isEmpty() || normalizedCode.length > 4096 || normalizedCode.any(Char::isWhitespace))
            throw LxnsException("invalid_code")
        withContext(NonCancellable) {
            // Save the new refresh token before honoring cancellation of a consumed code.
            try {
                saveToken(request(TOKEN_URL, mapOf(
                    "client_id" to CLIENT_ID, "grant_type" to "authorization_code", "code" to normalizedCode,
                    "redirect_uri" to REDIRECT_URI, "code_verifier" to pending.verifier,
                )))
            } catch (error: LxnsException) {
                if (error.code == "invalid_grant") secrets.write(pendingKey, null)
                throw error
            }
            secrets.write(pendingKey, null)
        }
        currentCoroutineContext().ensureActive()
    }

    suspend fun records(game: Game): JsonObject {
        val access = mutex.withLock {
            withContext(NonCancellable) {
                val refresh = secrets.read(tokenKey).value?.takeIf { it.isNotBlank() }
                    ?: throw LxnsException("invalid_grant")
                try {
                    saveToken(request(TOKEN_URL, mapOf(
                        "client_id" to CLIENT_ID, "grant_type" to "refresh_token", "refresh_token" to refresh,
                    )))
                } catch (error: LxnsException) {
                    if (error.code == "invalid_grant") secrets.write(tokenKey, null)
                    throw error
                }
            }
        }
        currentCoroutineContext().ensureActive()
        val url = if (game == Game.MAIMAI) "$BASE/api/v0/user/maimai/player/scores" else CHUNI_RECORDS_URL
        return request(url, bearer = access)
    }

    suspend fun songs(): JsonObject = request("$BASE/api/v0/chunithm/song/list")

    private fun pending(): LxnsPending? = secrets.read(pendingKey).value?.let {
        runCatching { json.decodeFromString<LxnsPending>(it) }.getOrNull()
    }?.takeIf { clock() - it.createdAt in 0..1_800_000 }

    private fun url(pending: LxnsPending): String = "$BASE/oauth/authorize?" + listOf(
        "response_type" to "code", "client_id" to CLIENT_ID, "redirect_uri" to REDIRECT_URI,
        "scope" to "read_player", "state" to pending.state, "code_challenge_method" to "S256",
        "code_challenge" to pending.verifier.encodeUtf8().sha256().base64Url().trimEnd('='),
    ).formUrlEncode()

    private fun saveToken(response: JsonObject): String {
        val access = response.required("access_token")
        val refresh = response.required("refresh_token")
        secrets.write(tokenKey, refresh)
        return access
    }

    private suspend fun request(address: String, form: Map<String, String>? = null, bearer: String? = null): JsonObject {
        val response = client.request(address) {
            expectSuccess = false
            accept(ContentType.Application.Json)
            bearer?.let { bearerAuth(it) }
            if (form != null) {
                method = HttpMethod.Post
                setBody(FormDataContent(Parameters.build { form.forEach { (key, value) -> append(key, value) } }))
            }
        }
        val payload = runCatching { json.parseToJsonElement(response.bodyAsText()) as? JsonObject }.getOrNull()
        currentCoroutineContext().ensureActive()
        val success = (payload?.get("success") as? JsonPrimitive)?.booleanOrNull
        if (!response.status.isSuccess() || success == false || payload?.string("error") != null) {
            val code = if (response.status.isSuccess()) (payload?.get("code") as? JsonPrimitive)?.intOrNull else response.status.value
            throw LxnsException(payload?.string("error") ?: when (code) {
                401 -> "unauthorized"
                403 -> "forbidden"
                404 -> "player_missing"
                429 -> "rate_limited"
                else -> "http_error"
            })
        }
        return payload ?: throw LxnsException("invalid_response")
    }

    private fun randomToken() = secureRandomBytes(32).toByteString().base64Url().trimEnd('=')
    private val tokenKey = "lxns.refresh"
    private val pendingKey = "lxns.pending"
    private fun JsonObject.required(key: String) = string(key)?.takeIf { it.isNotBlank() } ?: throw LxnsException("invalid_response")

    companion object {
        const val CLIENT_ID = "6228c084-1475-4f95-84a7-72f62a6bf269"
        const val REDIRECT_URI = "urn:ietf:wg:oauth:2.0:oob"
        const val BASE = "https://maimai.lxns.net"
        const val TOKEN_URL = "$BASE/api/v0/oauth/token"
        const val CHUNI_RECORDS_URL = "$BASE/api/v0/user/chunithm/player/scores"
    }
}

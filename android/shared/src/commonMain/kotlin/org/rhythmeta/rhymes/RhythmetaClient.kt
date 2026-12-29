package org.rhythmeta.rhymes


import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.*
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okio.Buffer
import okio.ByteString.Companion.toByteString
import kotlin.time.Clock

class StoredSecret(val value: String?)
interface RhythmetaSecretStore {
    @Throws(Exception::class) fun read(key: String): StoredSecret
    @Throws(Exception::class) fun write(key: String, value: String?)
}
@Serializable data class RhythmetaUser(val id:String,val email:String,val username:String,val usernameDiscriminator:String,val handle:String,val isAdmin:Boolean=false)
@Serializable data class RhythmetaSession(val user:RhythmetaUser,val accessToken:String,val refreshToken:String,val expiresIn:Int=900)
@Serializable private data class PendingLogin(val state:String,val verifier:String,val createdAt:Long)
@Serializable data class CloudBackup(val id:String,val game:String,val formatVersion:Int,val size:Long,val uncompressedSize:Long,val sha256:String,val deviceName:String,val clientVersion:String,val profileCount:Int,val committedAt:String,val downloadUrl:String)
@Serializable private data class BackupList(val backups:List<CloudBackup>)
@Serializable data class CommunityAliasSyncRow(
    val songIdentifier:String, val aliasText:String, val status:String="approved",
    val candidateId: String = "", val approvedAt: String? = null,
)
@Serializable private data class CommunityAliasSyncPage(
    val rows:List<CommunityAliasSyncRow> = emptyList(),
    val complete:Boolean = false,
    val nextCursor:String? = null,
)
@Serializable private data class Upload(val id:String,val uploadUrl:String,val headers:Map<String,String>)
class RhythmetaApiError(val status:Int, message:String):Exception(message)

class RhythmetaClient(private val secrets: RhythmetaSecretStore) {
    private val base = "https://api.rhythmeta.org"
    private val client = HttpClient {
        followRedirects = false
        install(io.ktor.client.plugins.HttpTimeout) {
            connectTimeoutMillis = 15000
            socketTimeoutMillis = 45000
            requestTimeoutMillis = 240000
        }
    }
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    private val mutableSession=MutableStateFlow(secrets.read("session").value?.let { runCatching { json.decodeFromString<RhythmetaSession>(it) }.getOrNull() })
    val session:StateFlow<RhythmetaSession?> = mutableSession
    private val refreshMutex=Mutex()
    private val callback="rhymes://auth/callback"
    private fun apply(value:RhythmetaSession?) { secrets.write("session",value?.let { json.encodeToString(it) });mutableSession.value=value }
    fun loginUrl(mode:String="login"):String {
        require(mode in setOf("login","register","forgot"))
        fun token()=secureRandomBytes(32).toByteString().base64Url().trimEnd('=')
        val pending=PendingLogin(token(),token(),Clock.System.now().toEpochMilliseconds())
        secrets.write("pending",json.encodeToString(pending))
        val challenge=pending.verifier.encodeToByteArray().toByteString().sha256().base64Url().trimEnd('=')
        return "https://dash.rhythmeta.org/?"+mapOf("client_id" to "rhymes","redirect_uri" to callback,"authMode" to mode,"code_challenge_method" to "S256","code_challenge" to challenge,"state" to pending.state).entries.joinToString("&") { "${it.key}=${it.value.encodeURLParameter()}" }
    }
    suspend fun handleCallback(value:String) {
        val url=Url(value)
        require(url.protocol.name=="rhymes"&&url.host=="auth"&&url.encodedPath=="/callback"&&url.fragment.isEmpty())
        val pending=json.decodeFromString<PendingLogin>(secrets.read("pending").value?:error("Login request expired."))
        val age=Clock.System.now().toEpochMilliseconds()-pending.createdAt
        require(age in 0..1_800_000&&url.parameters.getAll("state")==listOf(pending.state)&&url.parameters["result"]=="success") { "Login request does not match." }
        secrets.write("pending",null)
        val payload=request("auth/v1/session:exchange","POST",buildJsonObject {
            put("sessionCode",url.parameters["sessionCode"]?:error("Missing login code."));put("clientId","rhymes");put("redirectUri",callback);put("codeVerifier",pending.verifier)
        },authenticated=false)
        apply(json.decodeFromJsonElement(payload))
    }
    suspend fun checkSession() {
        if(session.value==null)return
        try { val user=json.decodeFromJsonElement<RhythmetaUser>(request("auth/v1/me"));session.value?.let { apply(it.copy(user=user)) } }
        catch(error:RhythmetaApiError) { if(error.status==401)apply(null);throw error }
    }
    suspend fun logout() {
        val token=session.value?.refreshToken
        try { if(token!=null)request("auth/v1/logout","POST",buildJsonObject { put("refreshToken",token) },false) }
        finally { apply(null);secrets.write("pending",null) }
    }
    private suspend fun request(path:String,method:String="GET",body:JsonElement?=null,authenticated:Boolean=true):JsonElement {
        val current=session.value
        if(authenticated&&current==null)throw RhythmetaApiError(401,"Sign in with your Rhythmeta account.")
        try { return send(path,method,body,if(authenticated)current?.accessToken else null) }
        catch(error:RhythmetaApiError) {
            if(!authenticated||error.status!=401||current==null)throw error
            refreshMutex.withLock {
                if(session.value?.refreshToken==current.refreshToken) {
                    try { apply(json.decodeFromJsonElement(send("auth/v1/refresh","POST",buildJsonObject { put("refreshToken",current.refreshToken) },null))) }
                    catch(refreshError:RhythmetaApiError) { if(refreshError.status in 400..499)apply(null);throw refreshError }
                }
            }
            return send(path,method,body,session.value?.accessToken?:throw error)
        }
    }
    private suspend fun send(path:String,verb:String,body:JsonElement?,token:String?):JsonElement {
        val response=client.request("${base.trimEnd('/')}/${path.trimStart('/')}") {
            method=HttpMethod.parse(verb);header("X-Rhythmeta-Client","app")
            if(token!=null)bearerAuth(token)
            if(body!=null){contentType(ContentType.Application.Json);setBody(body.toString())}
        }
        val text=response.bodyAsText()
        val payload=runCatching { json.parseToJsonElement(text) }.getOrElse { JsonObject(emptyMap()) }
        if(!response.status.isSuccess())throw RhythmetaApiError(response.status.value,(payload as? JsonObject)?.get("message")?.jsonPrimitive?.content?:SharedMessage.RequestFailed(response.status.value))
        return payload
    }
    suspend fun listBackups(clientId: String): List<CloudBackup> {
        require(clientId in listOf("rhymes", "maimaid", "chunithmd"))
        return json.decodeFromJsonElement<BackupList>(request("$clientId/v1/backups")).backups
            .onEach { require(it.game == clientId) }
    }
    /** Only verified rhymes snapshots may carry receipts for other clients. */
    suspend fun completedTransfers(
        entry: CloudBackup, parts: List<BackupSnapshot>, candidates: List<CloudBackup>,
    ): Set<String> {
        if (entry.game != "rhymes") return setOf(entry.game)
        val receipts = parts.flatMap { it.settings }.filter { it.key == TRANSFER_KEY }
        if (receipts.isNotEmpty()) {
            return receipts.flatMap { it.stringValues }.toSet().intersect(Game.entries.map { it.backupName }.toSet())
        }

        // Pre-receipt exports preserved source IDs and creation times. A game partition
        // alone is insufficient evidence: it may contain only native rhymes profiles.
        val completed = mutableSetOf<String>()
        for (part in parts) {
            val identities = part.profiles.associate { it.id to it.createdAt }
            for (legacy in candidates) {
                if (legacy.game != part.game || legacy.profileCount !in 1..identities.size ||
                    legacy.committedAt > entry.committedAt) continue
                val snapshot = try {
                    download(legacy).single()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // An unavailable legacy snapshot must not block a valid restore.
                    continue
                }
                if (snapshot.profiles.all { identities[it.id] == it.createdAt }) {
                    completed += part.game
                    break
                }
            }
        }
        return completed
    }

    suspend fun approvedAliases(game: Game): List<CommunityAliasSyncRow> {
        val rows = mutableListOf<CommunityAliasSyncRow>()
        val cursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val path = buildString {
                append(game.backupName).append("/v1/community/aliases:sync?limit=200")
                cursor?.let { append("&cursor=").append(it.encodeURLParameter()) }
            }
            val page = json.decodeFromJsonElement<CommunityAliasSyncPage>(request(path, authenticated = false))
            rows += page.rows
            cursor = page.nextCursor
            if (page.complete) break
            check(cursor != null && cursors.add(cursor)) { SharedMessage.AliasSyncIncompleteTryAgain() }
        } while (true)
        return rows.filter { it.status == "approved" && it.aliasText.isNotBlank() }
            .map { it.copy(aliasText = it.aliasText.trim()) }
            .distinctBy { it.songIdentifier to it.aliasText.lowercase() }
    }

    suspend fun votingBoard(game: Game, offset: Int): List<AliasCandidate> {
        val signedIn = session.value != null
        val path = "${game.backupName}/v1/community/candidates:votingBoard?limit=$AliasPageSize&offset=$offset"
        return json.decodeFromJsonElement<AliasRows>(request(path, authenticated = signedIn)).rows
    }

    suspend fun myAliases(game: Game, songId: String? = null): List<AliasCandidate> {
        val path = "${game.backupName}/v1/community/candidates:my?limit=200" +
            (songId?.let { "&songIdentifier=${it.encodeURLParameter()}" } ?: "")
        return json.decodeFromJsonElement<AliasRows>(request(path)).rows
    }

    suspend fun aliasDailyCount(game: Game): Int {
        val result = request("${game.backupName}/v1/community/candidates:dailyCount")
        return result.jsonObject.getValue("count").jsonPrimitive.int.coerceIn(0, CommunityAliasDailyQuota)
    }

    suspend fun submitAlias(game: Game, songId: String, alias: String): CommunitySubmitResult {
        require(songId.isNotEmpty() && alias.trim().length in 1..CommunityAliasMaxLength)
        return json.decodeFromJsonElement(request("${game.backupName}/v1/community/candidates", "POST",
            buildJsonObject { put("songIdentifier", songId); put("aliasText", alias.trim()) }))
    }

    suspend fun voteAlias(game: Game, id: String, support: Boolean): AliasVote {
        val path = "${game.backupName}/v1/community/candidates/${id.encodeURLParameter()}:vote"
        return json.decodeFromJsonElement(request(path, "POST", buildJsonObject {
            put("vote", if (support) 1 else -1)
        }))
    }

    suspend fun moderateAlias(game: Game, id: String, approve: Boolean) {
        check(session.value?.user?.isAdmin == true)
        val path = "${game.backupName}/v1/admin/candidates/${id.encodeURLParameter()}:setStatus"
        request(path, "POST", buildJsonObject { put("status", if (approve) "approved" else "rejected") })
    }

    suspend fun backup(raw: ByteArray, count: Int, deviceName: String) {

        val bytes=withContext(Dispatchers.Default) { gzipBackup(raw,true).also { require(it.size<=BackupCodec.MAX_COMPRESSED) } }
        val upload=json.decodeFromJsonElement<Upload>(request("rhymes/v1/backups","POST",buildJsonObject {
            put("formatVersion",1);put("size",bytes.size);put("uncompressedSize",raw.size);put("sha256",BackupCodec.sha256(bytes));put("deviceName",deviceName.take(128));put("clientVersion","1.0");put("profileCount",count)
        }))
        require(Url(upload.uploadUrl).protocol==URLProtocol.HTTPS)
        val response=client.put(upload.uploadUrl) { upload.headers.forEach { (key,value)->header(key,value) };setBody(bytes) }
        if(!response.status.isSuccess())throw RhythmetaApiError(response.status.value,"Backup upload failed.")
        request("rhymes/v1/backups/${upload.id}/commit","POST")
    }
    private fun validateDownload(backup: CloudBackup) {
        checkBackup(backup.game in listOf("maimaid", "chunithmd", "rhymes") && backup.formatVersion == 1,
            SharedMessage.UnsupportedBackupVersion())
        checkBackup(backup.size in 1..BackupCodec.MAX_COMPRESSED.toLong(), SharedMessage.BackupIsEmptyOrExceeds64Mib())
        checkBackup(Url(backup.downloadUrl).protocol == URLProtocol.HTTPS, SharedMessage.InvalidBackupDownloadUrl())
    }

    // The list has no game breakdown. Only use this prefix for button availability.
    suspend fun rhymesBackupGames(backup: CloudBackup): Set<Game> {
        require(backup.game == "rhymes")
        validateDownload(backup)
        val prefix = ByteArray(minOf(4096, backup.size.toInt()))
        return client.prepareGet(backup.downloadUrl) {
            header(HttpHeaders.AcceptEncoding, "identity")
            header("Range", "bytes=0-${prefix.lastIndex}")
        }.execute { response ->
            check(response.status.value == 206 || response.status.value == 200)
            val channel = response.bodyAsChannel()
            var offset = 0
            while (offset < prefix.size) {
                val count = channel.readAvailable(prefix, offset, prefix.size - offset)
                check(count >= 0)
                offset += count
            }
            BackupCodec.gamesInHeader(prefix, backup.uncompressedSize)
        }
    }

    suspend fun download(backup:CloudBackup):List<BackupSnapshot> {
        validateDownload(backup)
        val response=client.get(backup.downloadUrl){header(HttpHeaders.AcceptEncoding,"identity")}
        if(response.status!=HttpStatusCode.OK)throw RhythmetaApiError(response.status.value,"Backup download failed.")
        val channel=response.bodyAsChannel();val output=Buffer();val buffer=ByteArray(65536)
        while(true) {
            val count=channel.readAvailable(buffer);if(count<0)break
            if(output.size+count>backup.size){channel.cancel(null);throw BackupImportError(SharedMessage.DownloadExceedsTheRecordedBackupSize())}
            output.write(buffer,0,count)
        }
        val bytes=output.readByteArray()
        checkBackup(bytes.size.toLong() == backup.size, SharedMessage.IncompleteBackupDownloadAgain())
        checkBackup(BackupCodec.sha256(bytes) == backup.sha256, SharedMessage.Sha256MismatchDownloadAgain())
        return withContext(Dispatchers.Default){BackupCodec.decode(bytes, backup)}
    }
}

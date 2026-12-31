package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid
import okio.FileSystem
import okio.Path.Companion.toPath

// Export only the signed-in account’s receipts, without any user identifiers.
@Serializable
class IosArchive(val library: Library, private val transfers: Set<String> = emptySet()) {
    fun transferred(user: String, client: String) = "$user:$client" in transfers
    fun replacing(data: Library) = IosArchive(data, transfers)
    internal fun merged(data: Library, user: String, clients: Set<String>) =
        IosArchive(data, transfers + clients.map { "$user:$it" })

    @Throws(Exception::class)
    fun encoded() = if (transfers.isEmpty()) library.encode() else Json.encodeToString(serializer(), this)

    @Throws(Exception::class)
    suspend fun saveFile(path: String) = writeArchive(path) { encoded() }

    companion object {
        @Throws(Exception::class)
        suspend fun loadFile(path: String): IosArchive = withContext(Dispatchers.Default) {
            val json = try {
                FileSystem.SYSTEM.read(path.toPath()) { readUtf8() }
            } catch (_: okio.FileNotFoundException) { null }
            read(json)
        }

        @Throws(Exception::class)
        fun read(json: String?): IosArchive {
            if (json == null) return IosArchive(Library())
            val archive = try {
                Json.decodeFromString(serializer(), json)
            } catch (_: kotlinx.serialization.SerializationException) {
                // Earlier iOS versions persisted the Library directly.
                IosArchive(Library.decode(json))
            }
            val data = archive.library
            return if (data.active != null || data.profiles.isEmpty()) archive
                else archive.replacing(data.select(data.profiles.first().id))
        }
    }
}

// Once an atomic replacement starts, always deliver its outcome to the Swift writer.
private suspend fun writeArchive(path: String, encode: () -> String) = withContext(NonCancellable) {
    withContext(Dispatchers.Default) { replaceFile(path, encode()) }
}

private fun replaceFile(path: String, json: String) {
    val fs = FileSystem.SYSTEM
    val temp = "$path.new".toPath()
    try {
        fs.write(temp) { writeUtf8(json) }
        fs.atomicMove(temp, path.toPath())
    } catch (failure: Exception) {
        runCatching { fs.delete(temp, mustExist = false) }
        throw failure
    }
}

class IosImport(val archive: IosArchive, val staged: List<String>, private val encoded: String, val bindings: BindingChanges,
                val preferences: BackupPreferences?) {
    @Throws(Exception::class)
    suspend fun saveFile(path: String) = writeArchive(path) { encoded }

    val plays = archive.library.plays.count { !it.bestOnly }
}

class IosCloud private constructor(private val api: RhythmetaClient, private val bindings: CabinetBindings, directory: String) {
    private val root = directory.toPath()
    private val fs = FileSystem.SYSTEM
    val user get() = api.session.value?.user

    companion object {
        @Throws(Exception::class)
        fun open(secrets: RhythmetaSecretStore, directory: String, cipher: CabinetCipher) =
            IosCloud(RhythmetaClient(secrets), CabinetBindings(secrets, cipher), directory)
        fun isLocalAvatar(name: String): Boolean {
            val icon = MaiPresetAvatar.fromFile(name)
            val uuid = if (icon == null) name else name.removePrefix("icon-$icon-").removeSuffix(".png")
            return Uuid.parseOrNull(uuid) != null && (icon == null || name == "icon-$icon-$uuid.png")
        }
    }

    @Throws(Exception::class)
    fun loginUrl(mode: String) = api.loginUrl(mode)
    @Throws(Exception::class)
    suspend fun callback(url: String) {
        try {
            api.handleCallback(url)
        } catch (e: IllegalArgumentException) {
            throw BackupImportError("登录链接无效或已过期，请重新登录。", e)
        }
    }
    @Throws(Exception::class)
    suspend fun refresh() = api.checkSession()
    @Throws(Exception::class)
    suspend fun logout() = api.logout()
    @Throws(Exception::class)
    suspend fun list(client: String) = api.listBackups(client)
    @Throws(Exception::class)
    suspend fun games(entry: CloudBackup) = api.rhymesBackupGames(entry)

    @Throws(Exception::class)
    suspend fun approved(game: Game) = api.approvedAliases(game)
    @Throws(Exception::class)
    suspend fun submissions(game: Game, id: String?) = api.myAliases(game, id)
    @Throws(Exception::class)
    suspend fun daily(game: Game) = api.aliasDailyCount(game)
    @Throws(Exception::class)
    suspend fun submit(game: Game, id: String, text: String) = api.submitAlias(game, id, text)
    @Throws(Exception::class)
    suspend fun board(game: Game, offset: Int) = api.votingBoard(game, offset)
    @Throws(Exception::class)
    suspend fun vote(game: Game, id: String, support: Boolean) = api.voteAlias(game, id, support)
    @Throws(Exception::class)
    suspend fun moderate(game: Game, id: String, approve: Boolean) = api.moderateAlias(game, id, approve)

    @Throws(Exception::class)
    suspend fun backup(archive: IosArchive, device: String, preferences: BackupPreferences) = withContext(Dispatchers.Default) {
        val owner = user?.id ?: throw RhythmetaApiError(401, "登录已过期，请重新登录。")
        val data = archive.library
        val transferred = legacyBackupGames.map { it.backupName }.filter { archive.transferred(owner, it) }.toSet()
        val images = data.profiles.mapNotNull { profile ->
            val name = profile.avatarFile?.takeIf(::isLocalAvatar) ?: return@mapNotNull null
            profile.id to fs.read(root / name) { readByteArray() }
        }.toMap()
        api.backup(BackupCodec.encode(data, images, transferred, bindings.export(data, owner), preferences), data.profiles.size, device)
    }

    @Throws(Exception::class)
    suspend fun prepare(
        entry: CloudBackup, baseline: IosArchive, updates: CatalogUpdates, legacy: List<CloudBackup>,
        intlCutoff: String, validAvatar: (String) -> Boolean,
    ): IosImport = withContext(Dispatchers.Default) {
        val owner = user?.id ?: throw RhythmetaApiError(401, "登录已过期，请重新登录。")
        checkBackup(!baseline.transferred(owner, entry.game), "请刷新备份列表。")
        val replace = entry.game == "rhymes"
        val staged = mutableListOf<String>()
        try {
            val parts = api.download(entry)
            var data = if (replace) baseline.library.retainedForRestore(parts) else baseline.library
            val completed = api.completedTransfers(entry, parts, legacy)
            for (part in parts) {
                val game = Game.entries.single { it.backupName == part.game }
                val catalog = updates.status(game).value.installed
                    ?: throw BackupImportError(when (game) {
                        Game.MAIMAI -> "请先下载 maimai DX 曲库。"
                        Game.CHUNITHM -> "请先下载 CHUNITHM 曲库。"
                        Game.ONGEKI -> "请先下载 ONGEKI 曲库。"
                    })
                val images = part.profiles.mapIndexedNotNull { index, profile ->
                    if (profile.avatar.isEmpty() || data.profiles.any { it.game == game && it.sourceId == profile.id })
                        return@mapIndexedNotNull null
                    val icon = if (game == Game.MAIMAI) MaiPresetAvatar.fromUrl(profile.avatarUrl) else null
                    val uuid = Uuid.random().toString()
                    val name = if (icon == null) uuid else "icon-$icon-$uuid.png"
                    staged.add(name)
                    fs.write(root / name) { write(profile.avatar) }
                    checkBackup(validAvatar((root / name).toString()), "第 ${index + 1} 个档案的头像格式或尺寸不受支持。")
                    profile.id to name
                }.toMap()
                data = data.mergeBackup(part, catalog, images) { p, index ->
                    val version = p.gameVersion?.takeIf { it.isNotBlank() }
                        ?: index.automatic(p.game, p.server, intlCutoff)
                    index.badge(p.game, version)
                }
            }
            checkBackup(user?.id == owner && data.active != null, "请刷新备份列表。")
            val result = baseline.merged(data, owner, completed)
            IosImport(result, staged, result.encoded(), bindings.prepare(parts, baseline.library, data, owner, replace),
                if (replace) BackupPreferences.read(parts) else null)
        } catch (e: Exception) {
            staged.forEach { runCatching { fs.delete(root / it) }.getOrNull() }
            throw e
        }
    }
}

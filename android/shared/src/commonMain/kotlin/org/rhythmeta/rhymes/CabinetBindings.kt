package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val BINDINGS_KEY = "rhymes.sgwcmaidBindings"

interface CabinetCipher {
    @Throws(Exception::class)
    fun seal(json: String, account: String): ByteArray
    fun open(blob: ByteArray, account: String): String?
}

@Serializable
private data class LocalBinding(val userId: Long, val name: String)
@Serializable
private data class BackupBinding(val userId: Long, val playerName: String)

private fun Profile.supportsBinding() = game == Game.MAIMAI && server == Server.CN
private fun bindingKey(id: String) = "sgwcmaid.binding.$id"

class CabinetBindings(private val secrets: RhythmetaSecretStore, private val cipher: CabinetCipher) {
    fun export(data: Library, account: String): Map<String, ByteArray> =
        data.profiles.filter { it.supportsBinding() }.mapNotNull { profile ->
            val raw = secrets.read(bindingKey(profile.id)).value ?: return@mapNotNull null
            val local = Json.decodeFromString<LocalBinding>(raw)
            require(local.userId > 0)
            val wire = Json.encodeToString(BackupBinding(local.userId, local.name))
            profile.id to cipher.seal(wire, account)
        }.toMap()

    fun prepare(parts: List<BackupSnapshot>, before: Library, after: Library, account: String,
                replace: Boolean): BindingChanges {
        val changes = mutableMapOf<String, String?>()
        val existing = before.profiles.filter { it.supportsBinding() }.associateBy { it.id }
        if (replace) existing.keys.forEach { changes[bindingKey(it)] = null }
        val owners = after.profiles.filter { it.supportsBinding() }.associateBy { it.sourceId }
        for (part in parts) {
            if (part.game != Game.MAIMAI.backupName) continue
            val includesBindings = part.settings.any { it.key == BINDINGS_KEY && it.boolValue }
            for (remote in part.profiles) {
                if (!remote.server.equals("cn", true)) continue
                val owner = owners[remote.id] ?: continue
                val key = bindingKey(owner.id)
                val previous = existing[owner.id]
                if (!replace && previous != null && secrets.read(key).value != null) continue
                val blob = remote.sgwcmaidBinding
                val binding = if (blob.isEmpty() || blob.size > 65536) null else {
                    cipher.open(blob, account)?.let { json ->
                        runCatching { Json.decodeFromString<BackupBinding>(json) }.getOrNull()?.takeIf { it.userId > 0 }
                    }
                }
                // Older backups and unreadable blobs must not unlink the same local profile.
                if (binding == null && (!includesBindings || blob.isNotEmpty()) &&
                    previous != null && (previous.sourceId ?: previous.id) == remote.id) {
                    changes.remove(key)
                } else {
                    changes[key] = binding?.let { Json.encodeToString(LocalBinding(it.userId, it.playerName)) }
                }
            }
        }
        return BindingChanges(secrets, changes)
    }
}

// Apply only at commit, after checking the baseline. Undo partial keychain writes on failure.
class BindingChanges internal constructor(
    private val secrets: RhythmetaSecretStore, private val changes: Map<String, String?>,
) {
    private val original = mutableMapOf<String, String?>()

    @Throws(Exception::class)
    fun applyChanges() {
        for ((key, value) in changes) {
            val old = secrets.read(key).value
            if (old == value) continue
            original[key] = old
            secrets.write(key, value)
        }
    }

    @Throws(Exception::class)
    fun rollback() {
        var failure: Exception? = null
        for ((key, value) in original) {
            try { secrets.write(key, value) } catch (e: Exception) { failure = e }
        }
        failure?.let { throw it }
    }
}

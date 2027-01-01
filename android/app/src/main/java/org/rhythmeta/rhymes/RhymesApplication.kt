package org.rhythmeta.rhymes

import android.app.Application
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.rhythmeta.rhymes.core.data.AndroidSecretStore
import org.rhythmeta.rhymes.core.localization.installAppStrings
import org.rhythmeta.rhymes.core.ml.ScanFiles
import org.rhythmeta.rhymes.ui.catalog.SongPreferences
import org.rhythmeta.rhymes.ui.community.CommunityAliases
import org.rhythmeta.rhymes.ui.settings.CloudAccount
import org.rhythmeta.rhymes.ui.settings.imports.ImportSession

class RhymesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installAppStrings(this)
    }

    internal val sgwcmaid by lazy { SgwcmaidImport(this, AndroidSecretStore(this), BuildConfig.SGWCMAID_CONFIG) }
    internal val sdga by lazy { SdgaImport(this, AndroidSecretStore(this), BuildConfig.SDGA_CONFIG) }
    internal val egress by lazy { EgressIpService(kotlinx.serialization.json.Json { ignoreUnknownKeys = true }) }
    internal val otogame by lazy { OtogameClient() }
    internal val wahlapClient by lazy { WahlapClient() }
    internal val imports by lazy {
        val secrets = AndroidSecretStore(this)
        ScoreSource.entries.associateWith { ImportSession(ScoreImport(it, secrets)) }
    }
    internal val ratingWidgets by lazy { RatingWidgets(this) }
    internal val cloud by lazy { CloudAccount(this) }
    internal val communityAliases by lazy { CommunityAliases(this) }
    private val appearance by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }
    private val historyView by lazy {
        mutableIntStateOf(appearance.getInt("scoreHistory.view", 0).takeIf { it in 0..2 } ?: 0)
    }
    internal var scoreHistoryView: Int
        get() = historyView.intValue
        set(value) {
            historyView.intValue = value
            appearance.edit().putInt("scoreHistory.view", value).apply()
        }

    internal var preferenceRevision by mutableIntStateOf(0)
        private set
    private var songs: Map<Game, SongPreferences>? = null
    internal val songPreferences: Map<Game, SongPreferences>
        @Synchronized get() = songs ?: Game.entries.associateWith { SongPreferences(this, it) }.also { songs = it }

    @Synchronized
    internal fun reloadPreferences() {
        songs = Game.entries.associateWith { SongPreferences(this, it) }
        preferenceRevision++
    }
    internal val scanFiles by lazy { ScanFiles(noBackupFilesDir.resolve("scanner")) }
    val updates by lazy { CatalogUpdates(noBackupFilesDir.resolve("catalog").path) }
}

internal val LocalCatalogs = compositionLocalOf<Map<Game, InstalledCatalog>> { emptyMap() }

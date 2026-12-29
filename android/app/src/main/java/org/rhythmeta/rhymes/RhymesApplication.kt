package org.rhythmeta.rhymes

import android.app.Application
import androidx.compose.runtime.compositionLocalOf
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
    internal val songPreferences by lazy { Game.entries.associateWith { SongPreferences(this, it) } }
    internal val scanFiles by lazy { ScanFiles(noBackupFilesDir.resolve("scanner")) }
    val updates by lazy { CatalogUpdates(noBackupFilesDir.resolve("catalog").path) }
}

internal val LocalCatalogs = compositionLocalOf<Map<Game, InstalledCatalog>> { emptyMap() }

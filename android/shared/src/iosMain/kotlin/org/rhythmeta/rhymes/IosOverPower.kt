package org.rhythmeta.rhymes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object IosOverPower {
    @Throws(Exception::class)
    suspend fun load(catalog: InstalledCatalog, profile: Profile, library: Library, latest: String) =
        withContext(Dispatchers.Default) {
            catalog.overPowerReport(profile, library.playsFor(profile.id).asReversed(), latest)
        }
}

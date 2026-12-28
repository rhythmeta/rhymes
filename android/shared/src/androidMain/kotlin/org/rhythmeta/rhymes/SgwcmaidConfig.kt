package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable

/** Supplied by MAIMAID_SGWCMAID or the gitignored local configuration. */
@Serializable
internal class SgwcmaidConfig(
    val chimeUrl: String = "",
    val gameServer: String = "",
    val keychip: String = "",
    val aesKey: String = "",
    val aesIv: String = "",
    val apiSalt: String = "",
    val chimeSecret: String = "",
    val titleKey: String = "",
    val placeId: Int = 0,
    val regionId: Int = 0,
) {
    /**
     * The keychip, place ID and region ID are excluded: the build-time cabinet
     * catalog supplies them, and the legacy keychip only acts as a fallback.
     */
    val isComplete: Boolean
        get() = chimeUrl.isNotBlank() && gameServer.isNotBlank() && aesKey.length == 32 &&
            aesIv.length == 16 && apiSalt.isNotBlank() && chimeSecret.isNotBlank() &&
            titleKey.isNotBlank()
}

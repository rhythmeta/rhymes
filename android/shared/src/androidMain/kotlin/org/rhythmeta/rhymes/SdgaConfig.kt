package org.rhythmeta.rhymes

import kotlinx.serialization.Serializable

/**
 * Deployment values for the international-server (SDGA) import.
 *
 * Supplied at build time through the `MAIMAID_SDGA` environment variable or the
 * gitignored `local-secrets/sdga.json`, exactly like [SgwcmaidConfig]. An unset value
 * yields an empty config and the screen reports `sdga_not_configured`.
 */
@Serializable
internal data class SdgaConfig(
    val titleServerUrl: String = "",
    val aesKey: String = "",
    val aesIv: String = "",
    val obfuscateParam: String = "",
    val commonKey: String = "",
    val aimeHost: String = "",
    val aimePort: Int = 22345,
    val gameVersion: String = "1.65",
    val gameId: String = "SDGA",
    val keychip: String = "",
    val placeId: Int = 0,
    val regionId: Int = 0,
) {
    /**
     * The title server only needs the transport secrets; the cabinet values come from
     * the places catalog. The AES key is 32 characters (AES-256) and the AiMeDB key is
     * exactly 16 bytes (AES-128), matching the two independent ciphers of this deployment.
     */
    val isComplete: Boolean
        get() = titleServerUrl.isNotBlank() && aesKey.length == 32 && aesIv.length == 16 &&
            obfuscateParam.isNotBlank() && commonKey.length == 16 && aimeHost.isNotBlank()

    /** The servlet base always ends with `/`; every API appends only its own hash. */
    val servletBase: String
        get() = if (titleServerUrl.endsWith('/')) titleServerUrl else "$titleServerUrl/"
}

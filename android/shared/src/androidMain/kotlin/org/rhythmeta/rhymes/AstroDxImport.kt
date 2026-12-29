package org.rhythmeta.rhymes

import java.text.Normalizer

suspend fun astroDxBatch(bytes: ByteArray, profile: Profile, catalog: InstalledCatalog, version: String): ScoreBatch =
    astroDxBatch(AstroDxCacheCodec.decode(bytes), profile, catalog, version) {
        Normalizer.normalize(it, Normalizer.Form.NFKC)
    }

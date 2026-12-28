package org.rhythmeta.rhymes

import java.io.InputStream
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream

@OptIn(ExperimentalSerializationApi::class)
fun readChuniArchive(input: InputStream): ChuniArchive {
    val stream = input.buffered()
    stream.mark(3)
    if (stream.read() != 0xef || stream.read() != 0xbb || stream.read() != 0xbf) stream.reset()
    return try {
        archiveJson.decodeFromStream<ChuniArchive>(stream)
    } catch (_: IllegalArgumentException) {
        throw InvalidChuniArchive()
    }
}

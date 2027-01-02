@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.rhythmeta.rhymes.preview.ongeki

import kotlinx.cinterop.*
import org.rhythmeta.rhymes.PreviewData
import org.rhythmeta.rhymes.preview.chuni.ChartSound
import platform.posix.memcpy

/** Texture indices are stable for the lifetime of a preview, including difficulty changes. */
class IosOngekiTextures {
    internal val images = mutableMapOf<String, Bitmap>()
    fun register(name: String, index: Int, width: Int, height: Int) {
        images[name] = Bitmap(index, width, height)
    }
}

internal class OngekiArt(private val textures: IosOngekiTextures) {
    operator fun get(name: String) = textures.images[name]
    val background = textures.images.getValue("stage400101")
    val beamFrames = Array(100) { textures.images.getValue("Laser_Rate_$it") }
    val beamEdge = textures.images.getValue("Laser_Rate3_0")
    val colors = listOf("cor","lem","ame","pin","tur","lil","sla","gra","lim","aqu",
        "pea","yel","nil","orc","tea","whi","bla","red","grn","blu").map { "nt_linecolorful_$it" }
}

/** One native call per frame, independent of the number of notes or bullets. */
class IosOngekiStage @Throws(Exception::class) constructor(data: PreviewData.Ongeki, textures: IosOngekiTextures) {
    private val renderer = OngekiRenderer(data, OngekiArt(textures))
    private val canvas = Canvas()
    val sounds: List<ChartSound> = OngekiSounds.build(data.field)
    val aspectRatio get() = OngekiRenderer.ASPECT_RATIO
    val vertexBytes get() = canvas.used * 4
    val batchBytes get() = canvas.batchSize * 4

    fun prepare(time: Float, speed: Float, scale: Float, mirror: Boolean, effects: Boolean,
                judge: Boolean, position: Int, stealth: Boolean) {
        canvas.reset()
        renderer.draw(canvas, 608f, 608f / aspectRatio, time, speed, scale, mirror, effects, judge, position, stealth)
    }

    fun writeFrame(vertices: COpaquePointer, vertexCapacity: Int,
                   batches: COpaquePointer, batchCapacity: Int): Boolean {
        if (vertexBytes > vertexCapacity || batchBytes > batchCapacity) return false
        canvas.vertices.usePinned { memcpy(vertices, it.addressOf(0), vertexBytes.toULong()) }
        canvas.batches.usePinned { memcpy(batches, it.addressOf(0), batchBytes.toULong()) }
        return true
    }

    companion object {
        fun loopStart(id: Int) = OngekiCue.entries.first { it.index == id }.loop?.first ?: 0
        fun loopEnd(id: Int) = OngekiCue.entries.first { it.index == id }.loop?.second ?: 0
    }
}

package org.rhythmeta.rhymes.preview.ongeki

import android.content.res.AssetManager
import android.graphics.*
import org.json.JSONObject
import java.util.zip.ZipInputStream

/** Built from the play scene by scripts/pack_ongeki_android.py. */
internal class OngekiArt private constructor(assets: AssetManager) {
    companion object {
        private var cached: OngekiArt? = null

        @Synchronized fun load(assets: AssetManager): OngekiArt =
            cached ?: OngekiArt(assets).also { cached = it }
    }

    private val images = HashMap<String, Bitmap>()
    operator fun get(name: String) = images[name]

    val background = assets.open("ongeki/stage400101.webp").use {
        requireNotNull(BitmapFactory.decodeStream(it))
    }

    init {
        var aliases = JSONObject()
        ZipInputStream(assets.open("ongeki/play.zip").buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                val bytes = input.readBytes()
                when (entry.name) {
                    "aliases.json" -> aliases = JSONObject(bytes.decodeToString())
                    else -> images[entry.name.removeSuffix(".png")] =
                        requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { entry.name }
                }
            }
        }
        for (key in aliases.keys()) images[key] = images.getValue(aliases.getString(key))
        val side = images.getValue("fd_sidewall")
        images["fd_sidewall"] = Bitmap.createBitmap(side, 0, 0, side.width, side.height,
            Matrix().apply { setRotate(-90f) }, true)
        images["warning"] = warning()
        for (key in listOf("nt_ex_red", "nt_ex_flick", "nt_ex_vio", "nt_ex_pur", "nt_exhold_vio", "nt_exhold_pur")) {
            val mask = images.getValue(key)
            val blur = Paint().apply { maskFilter = BlurMaskFilter(10f, BlurMaskFilter.Blur.NORMAL) }
            val offset = IntArray(2)
            val halo = mask.extractAlpha(blur, offset)
            val glow = Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ARGB_8888)
            val paint = Paint().apply { color = 0xffffa000.toInt() }
            Canvas(glow).drawBitmap(halo, offset[0].toFloat(), offset[1].toFloat(), paint)
            images[key + "_glow"] = glow
        }
    }

    // Keep the warning in field coordinates. The same UVs work on an angled beam.
    private fun warning(): Bitmap {
        val result = Bitmap.createBitmap(448, 2464, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        fun layer(key: String, repeatX: Int, repeatY: Int, tint: Int) {
            val tile = images.getValue(key)
            paint.shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(result.width.toFloat() / (repeatX * tile.width),
                        result.height.toFloat() / (repeatY * tile.height))
                })
            }
            paint.colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
            canvas.drawRect(0f, 0f, result.width.toFloat(), result.height.toFloat(), paint)
        }
        layer("FX_Prepare_Line", 1, 1, 0x48ff6700)
        layer("FX_Prepare_Line2", 1, 70, 0x30ff8500)
        layer("FX_Laser_01Prepare_Line_Border", 7, 77, 0xeaffaa17.toInt())
        return result
    }

    val beamFrames = Array(100) { images.getValue("Laser_Rate_$it") }
    val beamEdge = images.getValue("Laser_Rate3_0")
    // TextureAssign order in the scene's NotesPrimitiveManager.
    val colors = listOf("cor","lem","ame","pin","tur","lil","sla","gra","lim","aqu",
        "pea","yel","nil","orc","tea","whi","bla","red","grn","blu")
        .map { "nt_linecolorful_$it" }
}

package org.rhythmeta.rhymes.ui.collectibles

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import ui.feice.mochi.navigation.rememberMochiNavSettled
import kotlin.math.atan2
import org.rhythmeta.rhymes.CardTiltTracker
import org.rhythmeta.rhymes.CardAppearance
import org.rhythmeta.rhymes.CardLabel
import org.rhythmeta.rhymes.Collectible
import org.rhythmeta.rhymes.R

@Composable
private fun rememberCardMotion(): State<Offset> {
    val context = LocalContext.current
    val view = LocalView.current
    val manager = remember(context) { context.getSystemService(SensorManager::class.java) }
    val motion = remember { mutableStateOf(Offset.Zero) }
    LifecycleResumeEffect(manager, view) {
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            val matrix = FloatArray(9)
            val tracker = CardTiltTracker()
            var rotation = -1
            override fun onSensorChanged(event: SensorEvent) {
                val gravity = event.sensor.type == Sensor.TYPE_GRAVITY || event.sensor.type == Sensor.TYPE_ACCELEROMETER
                if (!gravity) SensorManager.getRotationMatrixFromVector(matrix, event.values)
                fun axis(i: Int) = if (gravity) event.values[i] / SensorManager.GRAVITY_EARTH else matrix[6 + i]
                val display = view.display?.rotation ?: Surface.ROTATION_0
                val (x, y) = when (display) {
                    Surface.ROTATION_90 -> Offset(axis(1), -axis(0))
                    Surface.ROTATION_180 -> Offset(-axis(0), -axis(1))
                    Surface.ROTATION_270 -> Offset(-axis(1), axis(0))
                    else -> Offset(axis(0), axis(1))
                }
                if (rotation != display) {
                    rotation = display
                    tracker.reset()
                }
                tracker.update(-x, atan2(y, axis(2)), event.timestamp / 1e9)
                motion.value = Offset(tracker.x, tracker.y)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensor != null) manager?.registerListener(listener, sensor, 16_667)
        onPauseOrDispose {
            manager?.unregisterListener(listener)
            motion.value = Offset.Zero
        }
    }
    return motion
}

// Record inside the perspective transform so exports contain only the flat printed face.
internal class CardExport(private val layer: GraphicsLayer) {
    var loaded by mutableStateOf(false)
    private var ready = false

    fun capture(): Modifier = Modifier.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
        ready = loaded
    }

    suspend fun png(context: Context, id: Int): File? {
        if (!ready) return null
        return try {
            val bitmap = layer.toImageBitmap().asAndroidBitmap()
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "shared_jackets/cards").apply { mkdirs() }
                // Each clipboard URI must keep its own frame, even after the next export.
                val cutoff = System.currentTimeMillis() - 86_400_000L
                dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
                val file = File.createTempFile("ongeki-$id-", ".png", dir)
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                file
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
internal fun PrintedCard(
    item: Collectible, source: String?, printed: Boolean, foil: Boolean, export: CardExport,
    settings: CardAppearance, patches: List<CardPatch>,
) {
    // Match the grid texture, including its transparent inset. Record the whole
    // composited card, never the unrotated artwork inside its 3D layer.
    Box(
        Modifier.fillMaxWidth().aspectRatio(768f / 1052f).sharedCollectibleArtwork(source, card = true),
        contentAlignment = Alignment.Center,
    ) {
        CardSurface(item, printed, foil, export, settings, patches)
    }
}

@Composable
private fun CardSurface(
    item: Collectible, printed: Boolean, foil: Boolean, export: CardExport,
    settings: CardAppearance, patches: List<CardPatch>,
) {
    val card = item.card ?: return
    val skill = settings.skill(card)
    val (icon, ink) = when (skill.category) {
        "Boost" -> R.drawable.og_boost to Color(0xFFD52A42)
        "DangerBoost" -> R.drawable.og_boost_danger to Color(0xFFD52A42)
        "Guard" -> R.drawable.og_guard to Color(0xFF008B54)
        "DangerGuard" -> R.drawable.og_guard_danger to Color(0xFF008B54)
        "Support" -> R.drawable.og_assist to Color(0xFF098DC7)
        "DangerAttack" -> R.drawable.og_attack_danger to Color(0xFFD6680A)
        "Attack" -> R.drawable.og_attack to Color(0xFFD6680A)
        else -> null to Color.DarkGray
    }
    val settled by rememberMochiNavSettled()
    val lift by animateFloatAsState(
        targetValue = if (settled) 1f else 0f,
        animationSpec = tween(if (settled) 210 else 135),
        label = "cardLift",
    )
    var dragging by remember(item.id, printed, settled) { mutableStateOf(false) }
    var finger by remember(item.id, printed, settled) { mutableStateOf(Offset.Zero) }
    val sensor = if (printed && settled && !dragging) rememberCardMotion().value else Offset.Zero
    // Compose's default pixel tolerance is too large for normalized [-1, 1] input.
    val motion by animateOffsetAsState(sensor, spring(
        dampingRatio = .94f, stiffness = if (sensor == Offset.Zero) 310f else 1400f,
        visibilityThreshold = Offset(.001f, .001f),
    ), label = "cardMotion")
    val touchWeight by animateFloatAsState(if (dragging) 1f else 0f,
        spring(.92f, if (dragging) 2400f else 510f), visibilityThreshold = .001f, label = "cardTouch")
    // Animate only the handoff. Moving the finger updates the layer in the same frame.
    val tilt by remember(item.id, printed, settled) { derivedStateOf { motion + (finger - motion) * touchWeight } }
    val shape = RoundedCornerShape(percent = 5)
    BoxWithConstraints(Modifier.fillMaxWidth(720f / 768f).aspectRatio(720f / 1010f)
        .pointerInput(item.id, printed, settled) {
            if (!printed || !settled) return@pointerInput
            fun move(p: Offset) {
                finger = Offset((p.x * 2 / size.width - 1).coerceIn(-1f, 1f),
                    (p.y * 2 / size.height - 1).coerceIn(-1f, 1f))
            }
            detectDragGestures(onDragStart = { move(it); dragging = true },
                onDragEnd = { dragging = false }, onDragCancel = { dragging = false }) { change, _ ->
                change.consume()
                move(change.position)
            }
        }
        .graphicsLayer {
            if (printed) {
                rotationX = lift * (3f - tilt.y * 25f - 3f * kotlin.math.abs(tilt.y))
                rotationY = lift * (-5f + tilt.x * 30f + 5f * kotlin.math.abs(tilt.x))
                rotationZ = -2f * lift
            } else {
                rotationX = 0f
                rotationY = 0f
                rotationZ = 0f
            }
            cameraDistance = size.width * 5f
            this.shape = shape
            shadowElevation = 3.dp.toPx() * lift
            clip = true
        }.then(if (printed || !settings.original) export.capture().clip(shape) else Modifier)
        .border(1.dp, Color.White.copy(alpha = .72f), shape)) {
        val u = maxWidth / 100
        val em = with(LocalDensity.current) { u.toSp() }
        // Card textures have 24 transparent texels on either side and 21 above/below.
        Box(Modifier.matchParentSize().background(Color(0xFF493D42)).wrapContentSize(unbounded = true)) {
            Box(Modifier.requiredSize(u * (768f / 7.2f), u * (1052f / 7.2f))) {
                CollectibleArtwork(item, source = null, large = true, onLoaded = { export.loaded = true })
            }
        }
        if (export.loaded && settings.needsPatches && patches.isNotEmpty()) {
            val px = maxWidth / 720
            patches.forEach { patch ->
                if (settings.usesPatch(patch.index)) {
                    Image(patch.image, null, Modifier.absoluteOffset(px * patch.x, px * patch.y)
                        .requiredSize(px * patch.image.width, px * patch.image.height), contentScale = ContentScale.FillBounds)
                }
            }
            if (settings.shows(CardLabel.ATTRIBUTE) && !settings.shows(CardLabel.RARITY)) {
                val iconId = when (card.attribute) {
                    "Fire" -> R.drawable.og_fire
                    "Aqua" -> R.drawable.og_aqua
                    else -> R.drawable.og_leaf
                }
                Image(painterResource(iconId), null, Modifier.absoluteOffset(px * 3, px * 6)
                    .size(px * 120).clip(CircleShape))
            }
        }
        if (printed) {
            val mask = if (foil || settings.needsPatches) null else ImageBitmap.imageResource(when (item.rare) {
                "N", "R" -> R.drawable.og_mask_compact
                "SR" -> R.drawable.og_mask_sr
                else -> R.drawable.og_mask_wide
            })
            Box(Modifier.matchParentSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val t = tilt
                    val light = if (foil) foilLight(t)
                        else Offset(size.width * (.30f + .8f * t.x), size.height * (.24f + .72f * t.y))
                    val span = if (foil) diffractionSpan(t) * (.14f / .52f)
                        else Offset(size.width * .13f, size.height * (.055f + t.y * .045f))
                    if (foil) {
                        val band = diffractionSpan(t)
                        drawRect(Brush.linearGradient(spectrum, light - band, light + band), blendMode = BlendMode.Screen)
                    }
                    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0x0ACAFDFF),
                        Color.White.copy(if (foil) .22f else .10f), Color(0x0AFFA4DD), Color.Transparent),
                        light - span, light + span),
                        alpha = if (foil) .68f + .32f * t.getDistance().coerceAtMost(1f)
                            else (t.getDistance() * 2f).coerceAtMost(1f))
                    if (mask != null) drawImage(mask, dstSize = pixelSize(), blendMode = BlendMode.DstIn)
                    else if (foil && settings.hasHeader) {
                        drawRect(foilMask, blendMode = BlendMode.DstIn)
                    }
                }) {
                if (foil) {
                    Image(painterResource(R.drawable.og_fleck), null, Modifier.matchParentSize(),
                        alpha = .65f, contentScale = ContentScale.FillBounds)
                    Image(painterResource(R.drawable.og_emboss), null, Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
                    val prism = ImageBitmap.imageResource(R.drawable.og_prism)
                    Spacer(Modifier.matchParentSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            val t = tilt
                            val light = foilLight(t)
                            val span = diffractionSpan(t)
                            drawImage(prism, dstSize = pixelSize(), colorFilter = hueRotation(135f * t.x - 105f * t.y))
                            drawRect(Brush.linearGradient(flashes, light - span, light + span), blendMode = BlendMode.DstIn)
                        })
                }
            }
        }
        if (settings.bloom != 0) {
            val enhanced = settings.bloom == 2
            val mark = if (enhanced) R.drawable.og_bloom else R.drawable.og_kaika
            // The super bloom sprite is drawn at native size on a 720 × 1010 card.
            val placement = if (enhanced) {
                val px = maxWidth / 720
                Modifier.absoluteOffset(y = px * 138).width(px * 174)
            } else Modifier.absoluteOffset(u * 1.6f, u * 19f).width(u * 15f)
            Image(painterResource(mark), null, placement.aspectRatio(174f / 152f))
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = u * 4, vertical = u * 16)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                if (settings.shows(CardLabel.POWER)) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    @Composable
                    fun printPower(label: String, scale: Float) {
                        val style = TextStyle(color = Color(0xFF9A273D), fontSize = em * scale,
                            fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic,
                            lineHeight = em * scale * 1.05f)
                        val stroke = with(LocalDensity.current) { u.toPx() * (if (scale > 4f) .85f else .48f) }
                        Box {
                            BasicText(label, Modifier.clearAndSetSemantics {}, style = style.copy(
                                color = Color.White, drawStyle = Stroke(stroke, join = StrokeJoin.Round),
                                shadow = Shadow(Color(0xA022142C), Offset(1f, 2f), 3f)))
                            BasicText(label, style = style)
                        }
                    }
                    printPower("MAX攻撃力", 2.65f)
                    printPower(settings.power(card), 8f)
                }
                if (settings.shows(CardLabel.STARS)) Row(Modifier.padding(start = u, bottom = u)) {
                    val starSize = u * minOf(5f, 32f / card.maxStars.coerceAtLeast(1))
                    repeat(card.maxStars) {
                        Image(painterResource(R.drawable.og_star), null, Modifier.size(starSize))
                    }
                }
            }
            if (settings.shows(CardLabel.SKILL)) Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(
                Color(0xE8FFF6DC), Color(0xB8DAE9EF), Color(0xCAFFFAED)
            ))).border(.5.dp, Color.White.copy(.76f)), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Image(painterResource(icon), skill.category, Modifier.size(u * 12).background(Color(0xD9FFF7E7)))
                Column(Modifier.weight(1f)) {
                    BasicText(skill.name, Modifier.fillMaxWidth().background(ink).padding(horizontal = u),
                        style = TextStyle(color = Color.White, fontSize = em * 2.9f, lineHeight = em * 3.75f, fontWeight = FontWeight.Bold))
                    BasicText(skill.info, Modifier.fillMaxWidth().padding(u),
                        style = TextStyle(color = Color(0xFF182332), fontSize = em * 2.35f, lineHeight = em * 3f), minLines = 2)
                }
            }
        }
    }
}

// The attribute, rarity and optional grade are baked into the first 140 of
// 1010 rows. Fade the whole finish in below them so both layouts share one edge.
private val foilMask = Brush.verticalGradient(
    0f to Color.Transparent, .145f to Color.Transparent,
    .18f to Color.White.copy(.5f), .215f to Color.White,
    .52f to Color.White, .64f to Color.White.copy(.38f),
    .78f to Color.White.copy(.38f), .94f to Color.White,
)
private val flashes = listOf(.28f, .95f, .42f, .65f, 1f, .55f, .32f, .92f, .28f).map { Color.White.copy(it) }
private val spectrum = listOf(Color.Transparent, Color(0x128000FF), Color(0x1C00FFFF),
    Color(0x12FFFF00), Color.Transparent, Color(0x17FF2D77), Color(0x1F00FFFF), Color(0x0F8000FF), Color.Transparent)

private fun DrawScope.pixelSize() = IntSize(size.width.toInt(), size.height.toInt())
private fun DrawScope.foilLight(t: Offset) = Offset(size.width * (.38f + .54f * t.x), size.height * (.35f + .48f * t.y))
private fun DrawScope.diffractionSpan(t: Offset) =
    Offset(size.width * .52f, size.height * (.24f + .12f * t.y - .06f * t.x))

// SVG hue rotation preserves neutral highlights on the fixed foil texture.
private fun hueRotation(degrees: Float): ColorFilter {
    val radians = degrees * (Math.PI / 180).toFloat()
    val c = kotlin.math.cos(radians)
    val s = kotlin.math.sin(radians)
    val r = .213f * (1 - c)
    val g = .715f * (1 - c)
    val b = .072f * (1 - c)
    return ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
        r + c - .213f*s, g - .715f*s, b + .928f*s, 0f, 0f,
        r + .143f*s, g + c + .140f*s, b - .283f*s, 0f, 0f,
        r - .787f*s, g + .715f*s, b + c + .072f*s, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )))
}

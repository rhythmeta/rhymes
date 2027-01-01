package org.rhythmeta.rhymes.ui.collectibles

import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun collectibleLanguage(): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (locale.language) {
        "ja" -> "ja"
        "en" -> "en"
        "zh" -> if (locale.script == "Hant" || locale.country in listOf("TW", "HK", "MO")) "zh-Hant" else "zh-Hans"
        else -> "zh-Hans"
    }
}

@Composable
internal fun PartnerSection(id: Int, toast: MochiToastState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PartnerContent(id, toast)
    }
}

@Composable
private fun PartnerContent(id: Int, toast: MochiToastState) {
    val store = (LocalContext.current.applicationContext as RhymesApplication).updates.partners
    var media by remember(id) { mutableStateOf<PartnerMedia?>(null) }
    var animation by remember(id) { mutableStateOf<PartnerAnimation?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    var attempt by remember(id) { mutableIntStateOf(0) }
    LaunchedEffect(id, attempt) {
        failed = false
        try {
            store.media(id).collect { snapshot ->
                media = snapshot
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val asset = media?.animation
    LaunchedEffect(asset, attempt) {
        if (asset == null) return@LaunchedEffect
        try {
            val path = store.localFile(asset)
            animation = withContext(Dispatchers.IO) { PartnerAnimation(path) }
            failed = false
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    // Old cached manifests included unrelated fallback clips. Keep the
    // cached animation visible while fetching the filtered voice index.
    val voices = media?.takeIf { it.voiceRevision >= 2 }?.voices.orEmpty()
    var page by remember(id, voices) { mutableIntStateOf(0) }
    var current by remember(id) { mutableStateOf<PartnerAsset?>(null) }
    var loading by remember(id) { mutableStateOf(false) }
    val language = collectibleLanguage()
    val spoken = remember(voices) { voices.filter { it.text.isNotBlank() }.ifEmpty { voices } }
    var fromActor by remember(id) { mutableStateOf(false) }
    var bubble by remember(id) { mutableStateOf<PartnerAsset?>(null) }
    LaunchedEffect(bubble, current) {
        if (bubble != null && current == null) {
            delay(2200)
            bubble = null
        }
    }
    fun play(voice: PartnerAsset?, tapped: Boolean = false) {
        bubble = null
        fromActor = tapped
        loading = voice != null
        current = voice
    }
    MochiListSection(header = appString(R.string.text_animated_portrait)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val actor = animation
            when {
                actor != null -> actor.Display(onTap = {
                    val voice = spoken.filterNot { it == current }.randomOrNull() ?: spoken.firstOrNull()
                    if (voice != null) {
                        page = voices.indexOf(voice) / VOICES_PER_PAGE
                        play(voice, tapped = true)
                    }
                }) {
                    bubble?.let { line ->
                        VoiceBubble(line, language, Modifier.align(Alignment.BottomEnd))
                    }
                }
                failed -> MochiButton(onClick = { attempt++ }, style = MochiButtonStyle.Tonal) { Text(appString(R.string.text_reload_portrait)) }
                else -> Box(Modifier.fillMaxWidth().height(360.dp), contentAlignment = Alignment.Center) {
                    MochiActivityIndicator(size = 24.dp)
                }
            }
        }
    }
    if (voices.isEmpty()) return
    val clip = current
    if (clip != null) VoicePlayer(clip, { store.localFile(clip) }, {
        loading = false
        if (fromActor && clip.text.isNotBlank()) bubble = clip
    }) { error ->
        if (current == clip) {
            current = null
            if (error) {
                bubble = null
                toast.show(appString(R.string.text_could_not_play_voice_try_again))
            }
        }
    }
    val last = voices.lastIndex / VOICES_PER_PAGE
    MochiListSection(header = appString(R.string.text_partner_voice_lines, voices.size)) {
        VoicePagination(page, last) { page = it }
        voices.drop(page * VOICES_PER_PAGE).take(VOICES_PER_PAGE).forEach { voice ->
            val active = voice == current
            val subtitle = voice.text.takeIf { it.isNotBlank() }?.let { original ->
                listOfNotNull(original, voice.translation(language)).joinToString("\n")
            }
            MochiListRow(voice.label, subtitle = subtitle, onClick = {
                play(if (active) null else voice)
            }, trailing = {
                if (active && loading) MochiActivityIndicator(size = 18.dp)
                else MorphSymbol(if (active) "square" else "play", label = if (active) appString(R.string.text_stop) else appString(R.string.text_play))
            })
        }
        VoicePagination(page, last) { page = it }
    }
}

@Composable
private fun VoicePagination(page: Int, last: Int, select: (Int) -> Unit) {
    if (last <= 0) return
    val colors = MochiTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(appString(R.string.text_previous_page),
            modifier = Modifier.clickable(page > 0) { select(page - 1) }.padding(12.dp),
            color = if (page > 0) colors.primary else colors.onSurfaceVariant)
        Text("${page + 1} / ${last + 1}", style = MochiTheme.textStyles.subhead)
        Text(appString(R.string.text_next_page),
            modifier = Modifier.clickable(page < last) { select(page + 1) }.padding(12.dp),
            color = if (page < last) colors.primary else colors.onSurfaceVariant)
    }
}

private const val VOICES_PER_PAGE = 10

private fun PartnerAsset.translation(language: String) =
    translations[language]?.takeIf { it.isNotBlank() && it != text }

@Composable
private fun VoiceBubble(line: PartnerAsset, language: String, modifier: Modifier) {
    val colors = MochiTheme.colorScheme
    Box(modifier.padding(6.dp).widthIn(max = 238.dp)) {
        Box(Modifier.padding(start = 24.dp).size(16.dp).rotate(45f).background(colors.primary))
        Column(
            Modifier.padding(top = 7.dp).background(colors.primary, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(line.text, color = colors.onPrimary)
            line.translation(language)?.let {
                Text(it, style = MochiTheme.textStyles.subhead, color = colors.onPrimary.copy(alpha = 0.9f))
            }
        }
    }
}

@Composable
internal fun SystemVoices(
    voices: List<ChuniVoice>, labels: Map<String, String>, toast: MochiToastState,
    title: String = appString(R.string.chuni_system_voices),
) {
    val store = (LocalContext.current.applicationContext as RhymesApplication).updates.collectibleVoices
    var current by remember(voices) { mutableStateOf<ChuniVoice?>(null) }
    var loading by remember(voices) { mutableStateOf(false) }
    var page by remember(voices) { mutableIntStateOf(0) }
    val clip = current
    if (clip != null) VoicePlayer(clip, { store.localVoice(clip) }, { loading = false }) { error ->
        if (current == clip) {
            current = null
            if (error) toast.show(appString(R.string.text_could_not_play_voice_try_again))
        }
    }
    val last = voices.lastIndex / VOICES_PER_PAGE
    MochiListSection(header = title) {
        VoicePagination(page, last) { page = it }
        voices.drop(page * VOICES_PER_PAGE).take(VOICES_PER_PAGE).forEach { voice ->
            val active = voice == current
            MochiListRow(labels[voice.cue] ?: voice.cue, onClick = {
                loading = !active
                current = if (active) null else voice
            }, trailing = {
                if (active && loading) MochiActivityIndicator(size = 18.dp)
                else MorphSymbol(if (active) "square" else "play", label = appString(if (active) R.string.text_stop else R.string.text_play))
            })
        }
        VoicePagination(page, last) { page = it }
    }
}

@Composable
private fun VoicePlayer(clip: Any, file: suspend () -> String, prepared: () -> Unit, stop: (Boolean) -> Unit) {
    val owner = LocalLifecycleOwner.current
    key(clip) {
        val player = remember(owner) { MediaPlayer() }
        DisposableEffect(player) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) stop(false)
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
                player.release()
            }
        }
        LaunchedEffect(player) {
            try {
                val path = file()
                ensureActive()
                player.setOnPreparedListener {
                    it.start()
                    prepared()
                }
                player.setOnCompletionListener { stop(false) }
                player.setOnErrorListener { _, _, _ -> stop(true); true }
                player.setDataSource(path)
                player.prepareAsync()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { stop(true) }
        }
    }
}

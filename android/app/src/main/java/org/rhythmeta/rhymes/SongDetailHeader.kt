package org.rhythmeta.rhymes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiMarqueeText
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

internal data class DetailColors(val background: Color, val surface: Color, val selected: Color, val accent: Color)

@Composable
internal fun DetailCard(colors: DetailColors, border: Color = colors.accent, content: @Composable ColumnScope.() -> Unit) {
    val shape = MochiRoundedRectangle(18.dp)
    Column(Modifier.fillMaxWidth().background(colors.surface, shape)
        .border(0.5.dp, border.copy(alpha = 0.52f), shape).padding(16.dp), content = content)
}

@Composable
internal fun SongHeader(
    row: SongRow, game: Game, colors: DetailColors, version: String?, model: String?, onColor: (Int) -> Unit,
) {
    val context = LocalContext.current
    val song = row.song
    val catalog = LocalCatalogs.current[game]
    val styles = MochiTheme.textStyles
    val shape = MochiRoundedRectangle(26.dp)
    val scope = rememberCoroutineScope()
    val request = remember(model, context) {
        ImageRequest.Builder(context).data(model).allowHardware(false).build()
    }
    fun copy(value: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(value, value))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(220.dp)
            .dropShadow(shape, Shadow(radius = 24.dp, color = Color.Black, alpha = 0.15f, offset = DpOffset(0.dp, 18.dp)))
            .clip(shape).background(colors.surface), contentAlignment = Alignment.Center) {
            Symbol("music", colors.accent, 56)
            if (model != null) AsyncImage(
                model = request, contentDescription = row.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { state ->
                    scope.launch {
                        val color = withContext(Dispatchers.Default) {
                            val bitmap = state.result.drawable.toBitmap(config = Bitmap.Config.ARGB_8888)
                            val pixels = IntArray(bitmap.width * bitmap.height)
                            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                            JacketColors.average(pixels, bitmap.width, bitmap.height)
                        }
                        onColor(color)
                    }
                },
            )
        }
        Spacer(Modifier.height(14.dp))
        val title = row.displayTitle
        val artist = song?.artist?.ifBlank { "未知艺术家" } ?: row.subtitle
        MochiMarqueeText(title, Modifier.fillMaxWidth().height(34.dp).clickable { copy(title) },
            color = MochiTheme.colorScheme.onSurface,
            style = styles.navTitle.copy(fontSize = 25.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold))
        MochiMarqueeText(artist, Modifier.fillMaxWidth().height(24.dp).clickable { copy(artist) },
            color = colors.accent, style = styles.body.copy(fontSize = 17.sp, lineHeight = 23.sp))
        if (song == null) return@Column
        val aliases = remember(catalog, song) {
            catalog?.aliases?.get(song.id).orEmpty().map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(song.title, true) }.distinctBy { it.lowercase() }
        }
        if (aliases.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                aliases.forEach { alias ->
                    Text(alias, style = styles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clip(CircleShape).background(colors.surface).clickable { copy(alias) }
                            .padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }
        val info = listOfNotNull(
            song.bpm?.let { "timer" to it.toString().removeSuffix(".0") },
            song.category.ifBlank { if (game == Game.MAIMAI) "maimai" else "" }.takeIf { it.isNotBlank() }?.let { "grid-2x2" to it },
            version?.takeIf { it.isNotBlank() }?.let { "disc-3" to it },
            song.releaseDate?.takeIf { it.isNotBlank() }?.let { "calendar-days" to it },
        )
        if (info.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            val columns = if (info.size == 3 || maxWidth >= 520.dp) info.size else 2
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                info.chunked(columns).forEach { line ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        line.forEach { (icon, value) ->
                            Row(Modifier.weight(1f).clip(CircleShape).background(colors.surface)
                                .border(0.5.dp, colors.accent.copy(alpha = 0.58f), CircleShape)
                                .clickable { copy(value) }.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Symbol(icon, colors.accent, 16)
                                Spacer(Modifier.width(6.dp))
                                Text(value, style = styles.footnote, color = colors.accent, maxLines = 1)
                            }
                        }
                        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SongRegions(song: CatalogSong, game: Game, colors: DetailColors) {
    val catalog = LocalCatalogs.current[game]
    val theme = MochiTheme.colorScheme
    val regions = remember(catalog, song) {
        listOf(Triple(Server.JP, "🇯🇵", "日本"), Triple(Server.INTL, "🌏", "国际"), Triple(Server.CN, "🇨🇳", "中国"))
            .map { (server, flag, name) ->
                Triple(flag, name, catalog?.songs?.get(server)?.firstOrNull { it.id == song.id }?.playable == true)
            }
    }
    DetailCard(colors) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            regions.forEach { (flag, name, playable) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(flag, style = MochiTheme.textStyles.navTitle.copy(fontSize = 20.sp),
                        modifier = Modifier.alpha(if (playable) 1f else 0.45f))
                    Text(name, style = MochiTheme.textStyles.footnote,
                        color = if (playable) colors.accent else theme.onSurfaceVariant)
                }
            }
            if (game == Game.MAIMAI) {
                Spacer(Modifier.weight(1f))
                val tint = if (song.locked) {
                    if (theme.isDark) Color(0xFFD98B8B) else Color(0xFFB45F62)
                } else if (theme.isDark) Color(0xFF8FBC98) else Color(0xFF5F916B)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Symbol(if (song.locked) "lock" else "lock-open", tint, 16)
                    Text(if (song.locked) "需要解锁" else "无需解锁", color = tint, style = MochiTheme.textStyles.footnote)
                }
            }
        }
    }
}

@Composable
internal fun SongSearch(title: String, game: Game, colors: DetailColors) {
    val context = LocalContext.current
    val dark = MochiTheme.colorScheme.isDark
    val query = Uri.encode("${games[game.ordinal]} $title")
    DetailCard(colors) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Symbol("search", colors.accent, 20, "外部搜索")
            for (youtube in listOf(true, false)) {
                val bg = if (youtube) {
                    if (dark) Color(0xFF65373C) else Color(0xFFFFD9DD)
                } else if (dark) Color(0xFF24566A) else Color(0xFFD5F2FC)
                val fg = if (youtube) {
                    if (dark) Color(0xFFFFA0A9) else Color(0xFFC92D3B)
                } else if (dark) Color(0xFF8BDCF7) else Color(0xFF007EAA)
                val base = if (youtube) "https://www.youtube.com/results?search_query=" else "https://search.bilibili.com/all?keyword="
                Row(Modifier.weight(1f).height(40.dp).clip(MochiRoundedRectangle(12.dp)).background(bg).clickable {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(base + query))) }
                        .onFailure { Toast.makeText(context, "无法打开搜索", Toast.LENGTH_SHORT).show() }
                }, horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    Symbol(if (youtube) "play" else "music", fg, 17)
                    Text(if (youtube) "YouTube" else "bilibili", color = fg, style = MochiTheme.textStyles.subhead, maxLines = 1)
                }
            }
        }
    }
}

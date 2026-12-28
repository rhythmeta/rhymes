package org.rhythmeta.rhymes

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.time.LocalDate
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.*
import ui.feice.mochi.basic.*
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun RowScope.BestExportMenu(
    profile: Profile, catalog: InstalledCatalog?, poster: BestPoster?, settings: BestSettings,
    message: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark = MochiTheme.colorScheme.isDark
    val mai = profile.game == Game.MAIMAI
    var expanded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val items = persistentListOf(
        MochiItem("保存到相册", icon = { Symbol("download", it) }),
        MochiItem("分享", icon = { Symbol("share", it) }),
    )
    MochiBarGroupDropdownItem(
        expanded, { expanded = it }, items, onItemClick = { index ->
            expanded = false
            if (poster != null && !busy) {
                busy = true
                scope.launch {
                    var error = if (mai) "导出图片失败" else "无法生成图片"
                    try {
                        val image = renderPoster(context, profile, catalog, poster, settings, dark)
                        ensureActive()
                        if (index == 0) {
                            error = "保存失败"
                            try {
                                WebpImageExport.saveToGallery(context, image, "rhymes-best", "Empty Best image")
                                message(if (mai) "图片已保存到相册" else "已保存到相册")
                            } finally {
                                image.delete()
                            }
                        } else {
                            context.startActivity(WebpImageExport.chooserIntent(context, image, "rhymes Best 表"))
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        message(error)
                    } catch (failure: OutOfMemoryError) {
                        message(error)
                    } finally {
                        busy = false
                    }
                }
            }
        },
        enabled = poster != null && !busy,
    ) {
        MorphSymbol(if (busy) "hourglass" else "share", label = when {
            busy -> if (mai) "正在导出图片…" else "正在生成图片"
            mai -> "导出图片"
            else -> "分享"
        })
    }
}

private suspend fun renderPoster(
    context: Context, profile: Profile, catalog: InstalledCatalog?, poster: BestPoster,
    settings: BestSettings, dark: Boolean,
): File = withContext(Dispatchers.Default) {
    val avatar = profile.avatarFile?.let { AvatarFiles(context).file(it) }
    val version = profile.copy(gameVersion = settings.version ?: profile.gameVersion)
        .versionLabel(catalog?.versions ?: VersionIndex.bundled)
    val server = profile.server.displayName
    when (profile.game) {
        Game.MAIMAI -> checkNotNull(Best50ImageExporter.renderToCache(
            context, poster, profile.name, version, dark, server, avatar, settings,
        ))
        Game.CHUNITHM -> BestTableImageExporter.renderToCache(
            context, poster.old, poster.recent, poster.rating, settings.old, settings.recent,
            settings.filters.difficulties.map(::posterDifficulty), version, server,
            profile.name, avatar?.path, dark, LocalDate.now(),
        )
    }
}

// Keep one immutable URI per share. Both the gallery and Sharesheet use the original bytes.
internal suspend fun encodePoster(context: Context, bitmap: Bitmap, prefix: String = "rhymes-best-", quality: Int = 90): File = try {
    withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "best-posters").apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 86_400_000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        val file = File.createTempFile(prefix, ".webp", dir)
        try {
            file.outputStream().use { check(bitmap.compress(format, quality, it)) }
            file
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }
} finally {
    bitmap.recycle()
}

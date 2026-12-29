package org.rhythmeta.rhymes.ui.settings.imports

import android.annotation.SuppressLint
import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.text.Normalizer
import kotlinx.coroutines.*
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.MorphSymbol
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.home.HomeProfileCard
import org.rhythmeta.rhymes.ui.profile.versionLabel
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.*
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold

@Composable
internal fun OtogamePage(
    client: OtogameClient, player: Profile, best: Best?, profiles: List<Profile>,
    activate: suspend (String) -> Boolean, save: suspend ((Library) -> Library) -> Unit,
    back: () -> Unit, staticData: () -> Unit,
) {
    val catalog = LocalCatalogs.current[player.game]
    val browser = rememberMochiBrowserState()
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(client.connected) }
    var checking by remember { mutableStateOf<CompletableDeferred<String>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var taskProfile by remember { mutableStateOf<Profile?>(null) }
    var progress by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var notice by remember(player.id) { mutableStateOf<ImportNotice?>(null) }
    val busy = job != null
    val verifying = busy && !connected

    fun runTask(login: Boolean) {
        if (job != null) return
        notice = null
        taskProfile = player
        val task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (login) {
                    val pending = CompletableDeferred<String>()
                    checking = pending
                    val header = withTimeout(20_000) { pending.await() }
                    checking = null
                    client.verify(player.game, header)
                    return@launch
                }
                val data = catalog ?: return@launch
                progress = appString(R.string.text_fetching_play_history)
                val batch = withContext(Dispatchers.Default) {
                    client.fetch(player, data, player.versionLabel(data.versions),
                        normalize = { Normalizer.normalize(it, Normalizer.Form.NFKC) }) { page, total ->
                        progress = appString(R.string.text_fetched_pages, page, total)
                    }
                }
                ensureActive()
                saving = true
                progress = appString(R.string.text_saving_scores)
                lateinit var summary: ImportSummary
                var ratingUpdates = 0
                withContext(NonCancellable) {
                    save { library ->
                        val (merged, logs, ratings) = batch.merge(library)
                        summary = logs
                        ratingUpdates = ratings
                        merged
                    }
                }
                val title = when {
                    summary.updated > 0 -> appString(R.string.text_play_history_imported)
                    ratingUpdates > 0 -> appString(R.string.text_best_scores_updated)
                    summary.skipped > 0 && summary.skipped == summary.fetched -> appString(R.string.text_no_matching_charts)
                    else -> appString(R.string.text_no_new_plays_found)
                }
                val extra = if (ratingUpdates > 0) appString(R.string.text_ndx_pass_also_updated_best_scores_for, ratingUpdates) else ""
                notice = ImportNotice(title, appString(R.string.text_profile_japan_summary, player.name, games[player.game.ordinal], extra),
                    summary, showDuplicates = true)
            } catch (_: TimeoutCancellationException) {
                notice = ImportNotice(appString(R.string.text_no_sign_in_detected), appString(R.string.text_open_the_game_library_on_the_sign))
            } catch (e: CancellationException) {
                throw e
            } catch (_: OtogameExpired) {
                client.disconnect()
                notice = ImportNotice(appString(R.string.text_session_expired), appString(R.string.text_sign_in_to_otogame_again))
            } catch (_: Exception) {
                notice = when {
                    saving -> ImportNotice(appString(R.string.text_could_not_save), appString(R.string.text_check_the_target_profile_and_available_storage_detail))
                    login -> ImportNotice(appString(R.string.text_could_not_check_sign_in_status), appString(R.string.text_check_your_connection_and_game_sign_in))
                    else -> ImportNotice(appString(R.string.text_sync_failed), appString(R.string.text_cannot_fetch_otogame_play_history_check_your))
                }
            } finally {
                checking?.cancel()
                checking = null
                connected = client.connected
                saving = false
                taskProfile = null
                job = null
            }
        }
        job = task
        task.start()
    }

    MochiLargeTitleScaffold(title = appString(R.string.text_import_from_otogame), navigationIcon = { MochiBackButton(onClick = back) },
        contentSpacing = 12.dp) {
        MochiListSection {
            MochiListRow("Otogame", leading = { Symbol("history") },
                subtitle = if (player.game == Game.MAIMAI) appString(R.string.text_sync_the_last_four_pages_of_japanese)
                    else appString(R.string.text_sync_the_last_four_pages_of_japanese_detail))
        }
        MochiListSectionHeader(appString(R.string.text_target_profile))
        HomeProfileCard(player, best, profiles, activate, {})
        notice?.let { ImportResultCard(it) }
        MochiListSection(header = appString(R.string.text_step_1_sign_in),
            footer = if (!connected) appString(R.string.text_after_signing_in_open_the_song_library)
                else appString(R.string.text_japanese_profiles_share_this_session_disconnecting_clears)) {
            MochiListRow(when {
                verifying -> appString(R.string.text_checking_sign_in_status)
                connected -> appString(R.string.text_signed_in_to_otogame)
                else -> appString(R.string.text_open_otogame_sign_in_page)
            }, leading = {
                if (verifying) MochiActivityIndicator(size = 20.dp)
                else MorphSymbol(if (connected) "check" else "globe")
            }, enabled = !busy, chevron = !connected && !busy, onClick = if (connected) null else ({
                    notice = null
                    browser.open(player.game.otogameUrl)
                }))
            if (connected) {
                MochiListRow(appString(R.string.text_disconnect), leading = { Symbol("unlink") }, enabled = !busy, onClick = {
                    client.disconnect()
                    connected = false
                    notice = null
                })
            } else if (verifying) {
                MochiListRow(appString(R.string.text_stop_checking), leading = { Symbol("x") }, onClick = { job?.cancel() })
            } else if (!busy) {
                MochiListRow(appString(R.string.text_check_sign_in_again), leading = { Symbol("refresh-cw") }, onClick = { runTask(true) })
            }
        }
        if (busy && !verifying) {
            MochiListSection {
                MochiListRow(progress, leading = { MochiActivityIndicator(size = 22.dp) },
                    subtitle = taskProfile?.let { appString(R.string.text_profile_japan, it.name, games[it.game.ordinal]) })
            }
            if (!saving) ImportButton(appString(R.string.text_cancel), "x", primary = false) { job?.cancel() }
        } else if (connected) {
            MochiListSectionHeader(appString(R.string.text_step_2_import))
            if (catalog?.songs?.get(Server.JP).isNullOrEmpty()) {
                MochiListSection { MochiListRow(appString(R.string.text_download_song_data_first), onClick = staticData, chevron = true) }
            } else {
                ImportButton(appString(R.string.text_sync_play_history), "refresh-cw") { runTask(false) }
            }
        }
    }
    checking?.let { pending -> OtogameSessionCheck(taskProfile?.game ?: player.game, pending) }
    MochiBrowserSheet(browser, onDismiss = { runTask(true) })
}

// The browser and this short-lived session check share WebView's origin storage.
// Only accept an authenticated game request from the same HTTPS origin, never account API requests.
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OtogameSessionCheck(game: Game, pending: CompletableDeferred<String>) {
    AndroidView(
        modifier = Modifier.size(0.dp),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        request.url.scheme != "https" || request.url.host != "u.otogame.net"

                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse? {
                        val uri = request.url
                        if (uri.scheme == "https" && uri.host == "u.otogame.net" && uri.port in listOf(-1, 443)
                            && uri.path?.startsWith("/api/game/") == true) {
                            val auth = request.requestHeaders.entries.firstOrNull { it.key.equals("Authorization", true) }?.value
                            if (auth != null && auth.startsWith("Bearer ", true)) pending.complete(auth)
                        }
                        return null
                    }
                }
                loadUrl(game.otogameUrl)
            }
        },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}

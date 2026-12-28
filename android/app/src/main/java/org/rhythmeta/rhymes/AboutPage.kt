package org.rhythmeta.rhymes

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.*
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLargeTitleScaffold
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun AboutPage(back: () -> Unit, licenses: () -> Unit) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credits = remember { CreditsState() }
    var sharing by remember { mutableStateOf(false) }
    var showNotice by remember { mutableStateOf(false) }

    MochiLargeTitleScaffold(appString(R.string.text_about), navigationIcon = { MochiBackButton(onClick = back) }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(112.dp).scale(1.5f))
            Text(stringResource(R.string.app_name), style = MochiTheme.textStyles.largeTitle)
            Text("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onPrimary,
                modifier = Modifier.padding(top = 10.dp)
                    .background(MochiTheme.colorScheme.primary, MochiCapsule)
                    .padding(horizontal = 12.dp, vertical = 4.dp))
            Text(appString(R.string.text_a_companion_app_for_maimai_dx_and), style = MochiTheme.textStyles.subhead,
                color = MochiTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
            Row(
                modifier = Modifier.padding(top = 12.dp)
                    .clip(MochiCapsule)
                    .background(MochiTheme.colorScheme.primary.copy(alpha = 0.1f))
                    .clickable(role = Role.Button) { showNotice = true }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Symbol("refresh-cw", size = 15)
                Text(appString(R.string.text_check_for_updates), style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.primary)
            }
        }
        MochiListSection(header = appString(R.string.text_app)) {
            Setting("bug", if (sharing) appString(R.string.text_preparing_logs) else appString(R.string.text_send_logs), appString(R.string.text_share_device_info_and_recent_app_warnings)) {
                if (!sharing) {
                    sharing = true
                    scope.launch {
                        try {
                            shareDiagnosticLog(context)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Toast.makeText(context, appString(R.string.text_could_not_share_logs_try_again_later), Toast.LENGTH_SHORT).show()
                        } finally {
                            sharing = false
                        }
                    }
                }
            }
        }
        AuthorSection()
        MochiListSection(header = appString(R.string.text_project)) {
            Setting("git-branch", appString(R.string.text_github_repository), "rhythmeta/rhymes") {
                runCatching { handler.openUri("https://github.com/rhythmeta/rhymes") }.onFailure {
                    Toast.makeText(context, appString(R.string.text_could_not_open_the_github_repository), Toast.LENGTH_SHORT).show()
                }
            }
            Setting("file-text", appString(R.string.text_open_source_licenses), appString(R.string.text_licenses_for_rhymes_and_its_dependencies), action = licenses)
        }
        MochiListSection(header = appString(R.string.text_credits)) {
            CreditsPlayground(credits, onOpen = { url ->
                runCatching { handler.openUri(url) }.onFailure {
                    Toast.makeText(context, appString(R.string.text_could_not_open_link), Toast.LENGTH_SHORT).show()
                }
            })
        }
    }
    MochiDialog(visible = showNotice, onDismissRequest = { showNotice = false },
        title = appString(R.string.text_check_for_updates), message = appString(R.string.text_this_feature_is_not_yet_available_in),
        actions = persistentListOf(MochiDialogAction(appString(R.string.text_ok)) { showNotice = false }))
}

@Composable
private fun AuthorSection() {
    val context = LocalContext.current
    val handler = LocalUriHandler.current
    fun openProfile() {
        runCatching { handler.openUri("https://github.com/Shikochin") }.onFailure {
            Toast.makeText(context, appString(R.string.text_could_not_open_github_profile), Toast.LENGTH_SHORT).show()
        }
    }
    MochiListSection(header = appString(R.string.text_developer)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = MochiListDefaults.RowPadding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MochiAvatarButton(onClick = ::openProfile, size = 56.dp) {
                Box(Modifier.matchParentSize().background(MochiAvatarDefaults.Gradient),
                    contentAlignment = Alignment.Center) {
                    Text("西", style = MochiTheme.textStyles.body, color = Color.White)
                    AsyncImage("https://avatars.githubusercontent.com/u/60309542?v=4", appString(R.string.text_developer_avatar),
                        Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("西宮 缄", style = MochiTheme.textStyles.body)
                Text("@Shikochin", style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.onSurfaceVariant)
            }
        }
        MochiListRow(title = "GitHub", value = "Shikochin", onClick = ::openProfile, chevron = true,
            leading = {
                MochiIonicon("logo-github", style = MochiIconStyle.Filled, size = 22.dp,
                    tint = MochiTheme.colorScheme.primary)
            })
    }
}

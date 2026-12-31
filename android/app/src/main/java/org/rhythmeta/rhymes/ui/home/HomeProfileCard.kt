package org.rhythmeta.rhymes.ui.home

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.rhythmeta.rhymes.*
import org.rhythmeta.rhymes.R
import org.rhythmeta.rhymes.core.localization.appString
import org.rhythmeta.rhymes.ui.components.AvatarFiles
import org.rhythmeta.rhymes.ui.components.PlayerAvatar
import org.rhythmeta.rhymes.ui.components.Symbol
import org.rhythmeta.rhymes.ui.components.displayName
import org.rhythmeta.rhymes.ui.components.games
import org.rhythmeta.rhymes.ui.profile.ProfileEditor
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.MochiCounterText
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.list.*
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.shape.mochiFocusRing
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun HomeProfileCard(
    profile: Profile?,
    best: Best?,
    profiles: List<Profile>,
    activateProfile: suspend (String) -> Boolean,
    onOpenProfiles: () -> Unit,
    saveProfile: (suspend (Profile) -> Unit)? = null,
) {
    val colors = MochiTheme.colorScheme
    val cardShape = MochiRoundedRectangle(MochiListDefaults.SectionCorner)
    val container = MochiDefaults.groupedContainer()
    val others = remember(profiles, profile?.id) { profiles.filter { it.id != profile?.id } }
    val canSwitch = profile != null && others.isNotEmpty()
    val context = LocalContext.current.applicationContext
    val avatars = remember(context) { AvatarFiles(context) }
    LaunchedEffect(others) {
        others.mapNotNull { it.avatarFile }.distinct().forEach { avatars.read(it) }
    }
    val editSheet = rememberMochiSheetState()
    var editing by remember { mutableStateOf<Profile?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun edit() {
        val current = profile
        if (current == null) {
            onOpenProfiles()
            return
        }
        if (saveProfile == null) return
        editing = current
        saveFailed = false
        editSheet.show()
    }

    fun store(draft: Profile, cropped: Bitmap?) {
        if (saving || saveProfile == null) return
        val original = editing ?: return
        saving = true
        saveFailed = false
        scope.launch {
            var newFile: String? = null
            try {
                withContext(NonCancellable) {
                    newFile = cropped?.let { avatars.write(it) }
                    val updated = draft.copy(avatarFile = newFile ?: draft.avatarFile)
                    saveProfile(updated)
                    if (original.avatarFile != updated.avatarFile) avatars.remove(original.avatarFile)
                    editSheet.hide()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                newFile?.let { avatars.remove(it) }
                saveFailed = true
            } finally {
                saving = false
            }
        }
    }

    if (profile != null && canSwitch) {
        val cards = remember(profile, others) { (listOf(profile) + others).withIndex().toPersistentList() }
        var expanded by remember { mutableStateOf(false) }
        var switching by remember { mutableStateOf(false) }
        var switchFailed by remember { mutableStateOf(false) }
        BackHandler(expanded && editing == null) { expanded = false }

        fun expand() {
            if (switching) return
            expanded = true
        }

        Box(Modifier.fillMaxWidth()) {
            MochiCardStack(
                items = cards,
                key = { it.index },
                title = appString(R.string.text_switch_profile),
                cornerRadius = MochiListDefaults.SectionCorner,
                modifier = Modifier.fillMaxWidth()
                    .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
                expanded = expanded,
                enabled = expanded && !switching,
                onExpandedChange = {
                    expanded = it
                },
                onCardClick = { (_, target) ->
                    if (target.id == profile.id) {
                        if (saveProfile == null) expanded = false else edit()
                    } else if (!switching) {
                        switching = true
                        expanded = false
                        scope.launch {
                            try {
                                switchFailed = !activateProfile(target.id)
                            } finally {
                                switching = false
                            }
                        }
                    }
                },
            ) { (index, item) ->
                // Keep the front slot composed so Mochi can animate each changed value.
                HomeProfileCardContent(item, if (index == 0) best?.rating else LocalProfileBests.current[item]?.rating) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        ProfileGameIcon(item.game, when {
                            index != 0 -> appString(R.string.text_switch_to_this_profile)
                            saveProfile == null -> appString(R.string.text_collapse_profiles)
                            else -> appString(R.string.text_edit_current_profile)
                        })
                    }
                }
            }
            if (!expanded) {
                Box(
                    Modifier.matchParentSize()
                        .mochiFocusRing(cardShape)
                        .combinedClickable(
                            enabled = !switching,
                            interactionSource = null,
                            indication = mochiPressIndication(cardShape),
                            role = Role.Button,
                            onClickLabel = if (saveProfile == null) appString(R.string.text_switch_profile) else appString(R.string.text_edit_profile),
                            onLongClickLabel = appString(R.string.text_switch_profile),
                            onLongClick = { expand() },
                            onClick = { if (saveProfile == null) expand() else edit() },
                        )
                        .padding(end = 16.dp, top = 22.dp),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    // The card owns the artwork throughout the stack transition.
                    Spacer(
                        Modifier.size(48.dp)
                            .semantics { contentDescription = games[profile.game.ordinal] }
                            .clickable(
                                enabled = !switching,
                                interactionSource = null,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = appString(R.string.text_switch_profile),
                                onClick = { expand() },
                            ),
                    )
                }
            }
        }
        MochiDialog(
            visible = switchFailed,
            onDismissRequest = { switchFailed = false },
            title = appString(R.string.text_could_not_switch_profiles),
            message = appString(R.string.text_try_again_later),
            actions = persistentListOf(MochiDialogAction(appString(R.string.text_ok)) { switchFailed = false }),
        )
    } else {
        val action = if (profile != null && saveProfile == null) Modifier else {
            Modifier.mochiFocusRing(cardShape)
                .combinedClickable(
                    interactionSource = null,
                    indication = mochiPressIndication(cardShape),
                    role = Role.Button,
                    onClickLabel = if (profile == null) appString(R.string.text_create_profile) else appString(R.string.text_edit_profile),
                    onClick = { edit() },
                )
        }
        Box(Modifier.fillMaxWidth().clip(cardShape).background(container).then(action)) {
            HomeProfileCardContent(profile, best?.rating) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (profile == null) Symbol("chevron-right", tint = colors.onSurfaceVariant, size = 20)
                    else ProfileGameIcon(profile.game, if (saveProfile != null) appString(R.string.text_edit_profile) else null)
                }
            }
        }
    }

    MochiSheet(state = editSheet, onDismiss = {
        editing = null
        saveFailed = false
    }) {
        key(editing?.id) {
            editing?.let { original ->
                ProfileEditor(
                    original = original,
                    avatars = avatars,
                    busy = saving,
                    cancel = { editSheet.hide() },
                    save = ::store,
                )
            }
        }
    }
    MochiDialog(
        visible = saveFailed,
        onDismissRequest = { saveFailed = false },
        title = appString(R.string.text_could_not_save_profile),
        message = appString(R.string.text_check_available_storage_and_retry),
        actions = persistentListOf(MochiDialogAction(appString(R.string.text_ok)) { saveFailed = false }),
    )
}

@Composable
internal fun HomeProfileCardContent(
    profile: Profile?,
    rating: Double?,
    trailing: @Composable () -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val type = MochiTheme.textStyles
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(60.dp)) {
            PlayerAvatar(profile?.avatarFile, 56.dp)
            if (profile != null && rating != null) {
                ProfileRatingBadge(
                    game = profile.game,
                    rating = rating,
                    modifier = Modifier.align(Alignment.BottomEnd),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MochiBlurText(
                    text = profile?.name ?: appString(R.string.text_unbound_user),
                    modifier = Modifier.weight(1f, fill = false),
                    style = type.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (profile != null) {
                    val serverTint = serverBadgeTint(profile.server)
                    MochiBadge(
                        text = profile.server.displayName,
                        color = serverTint.copy(alpha = 0.14f),
                        contentColor = serverTint,
                    )
                }
            }
            if (profile == null) {
                Text(
                    text = appString(R.string.text_create_profile),
                    style = type.subhead,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            } else if (!profile.title.isNullOrBlank()) {
                MochiBlurText(
                    text = profile.title,
                    style = type.footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

@Composable
internal fun ratingGlow(game: Game, rating: Double, size: Int): Shadow? {
    if (game != Game.ONGEKI || rating < 20) return null
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { size.sp.toPx() * .15f }
    return Shadow(color = if (rating >= 21) Color(0x9959CFFF) else Color(0x99FF8BD6), blurRadius = radius)
}

@Composable
internal fun ratingBrush(game: Game, rating: Double): Brush {
    val colors = MochiTheme.colorScheme
    val gradient = if (game == Game.MAIMAI) {
        RatingBadgeColors.maimai(rating.toInt(), dimOnLightSurface = !colors.isDark)
    } else if (game == Game.ONGEKI) {
        RatingBadgeColors.ongeki(rating, darkTheme = colors.isDark)
    } else {
        RatingBadgeColors.chunithm(rating, darkTheme = colors.isDark)
    }
    val palette = gradient.colors.map { Color(it) }
    return if (gradient.vertical) {
        Brush.verticalGradient(palette)
    } else {
        Brush.linearGradient(palette, start = Offset.Zero, end = Offset.Infinite)
    }
}

@Composable
private fun ProfileRatingBadge(game: Game, rating: Double, modifier: Modifier = Modifier) {
    val colors = MochiTheme.colorScheme
    val brush = ratingBrush(game, rating)
    val style = MochiTheme.textStyles.footnote.copy(
        fontSize = 11.sp,
        shadow = ratingGlow(game, rating, 11),
        lineHeight = 13.sp,
        fontWeight = FontWeight.SemiBold,
        textMotion = TextMotion.Animated,
    )
    val value: Long
    val format: (Long) -> String
    if (game == Game.MAIMAI) {
        value = rating.roundToLong()
        format = { it.toString() }
    } else if (game == Game.ONGEKI) {
        value = (rating * 1000).roundToLong()
        format = { "%d.%03d".format(Locale.ROOT, it / 1000, it % 1000) }
    } else {
        value = (rating * 100).roundToLong()
        format = { "%d.%02d".format(Locale.ROOT, it / 100, it % 100) }
    }
    Box(
        modifier = modifier
            .height(17.dp)
            .widthIn(min = 17.dp)
            .background(if (colors.isDark) Color(0xFF121212) else Color(0xFFF2F2F2), MochiCapsule)
            .border(1.dp, if (colors.isDark) Color(0x52FFFFFF) else Color(0x38000000), MochiCapsule)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(brush = brush, blendMode = BlendMode.SrcIn)
                },
            contentAlignment = Alignment.Center,
        ) {
            MochiCounterText(
                value = value,
                color = Color.White,
                style = style,
                format = format,
            )
        }
    }
}

@Composable
internal fun serverBadgeTint(server: Server): Color {
    val colors = MochiTheme.colorScheme
    return when (server) {
        Server.JP -> if (colors.isDark) Color(0xFFFF98A5) else Color(0xFFAB2845)
        Server.INTL -> if (colors.isDark) Color(0xFF91BEFF) else Color(0xFF245BAA)
        Server.CN -> if (colors.isDark) Color(0xFFFFB577) else Color(0xFF964509)
    }
}

@Composable
internal fun ProfileGameIcon(game: Game, action: String? = null) {
    val icon = when (game) {
        Game.ONGEKI -> {
            Symbol("music", MochiTheme.colorScheme.primary, 32, listOfNotNull("ONGEKI", action).joinToString("，"))
            return
        }
        Game.MAIMAI -> R.drawable.profile_maimaid
        Game.CHUNITHM -> R.drawable.profile_chunithmd
    }
    Image(
        painter = painterResource(icon),
        contentDescription = listOfNotNull(games[game.ordinal], action).joinToString("，"),
        modifier = Modifier.size(32.dp),
        colorFilter = ColorFilter.tint(MochiTheme.colorScheme.primary),
    )
}

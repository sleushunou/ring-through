package com.sl.ringthrough.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.sl.ringthrough.AppSound
import com.sl.ringthrough.ChannelSound
import com.sl.ringthrough.R
import com.sl.ringthrough.SoundStatus
import com.sl.ringthrough.Tone
import com.sl.ringthrough.VibrationStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface SoundsState {
    data object Loading : SoundsState
    data object ListenerStopped : SoundsState
    data object NotAssociated : SoundsState
    data class Failed(val reason: String) : SoundsState
    data class Ready(val apps: List<AppSound>, val dynamicTones: List<Tone>) : SoundsState
}

class SoundsActions(
    val back: () -> Unit,
    val associate: () -> Unit,
    val pickSound: (AppSound) -> Unit,
    val pickFile: (AppSound) -> Unit,
    val setTone: (AppSound, Tone) -> Unit,
    val previewTone: (Tone) -> Unit,
    val setVibration: (AppSound, VibrationStyle) -> Unit,
    val previewVibration: (VibrationStyle) -> Unit,
    val stopPreview: () -> Unit,
    val reset: (AppSound) -> Unit,
    val openAppSettings: (AppSound) -> Unit,
    val openChannelSettings: (AppSound, ChannelSound) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundsScreen(state: SoundsState, actions: SoundsActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.section_sounds)) },
                navigationIcon = {
                    IconButton(onClick = actions.back) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when (state) {
            SoundsState.Loading -> Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            SoundsState.ListenerStopped -> Message(stringResource(R.string.sounds_listener_stopped), modifier)
            SoundsState.NotAssociated -> Message(stringResource(R.string.sounds_associate_hint), modifier) {
                Button(onClick = actions.associate) { Text(stringResource(R.string.sounds_associate)) }
            }
            is SoundsState.Failed -> Message(stringResource(R.string.sounds_read_failed, state.reason), modifier)
            is SoundsState.Ready -> AppList(state, actions, modifier)
        }
    }
}

@Composable
private fun Message(text: String, modifier: Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        action()
    }
}

@Composable
private fun AppList(state: SoundsState.Ready, actions: SoundsActions, modifier: Modifier) {
    var expandedApp by rememberSaveable { mutableStateOf<String?>(null) }
    val appsByStatus = state.apps.groupBy { it.status }
    LazyColumn(modifier) {
        item {
            Text(
                stringResource(R.string.sounds_list_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        SoundStatus.entries.forEach { status ->
            val section = appsByStatus[status] ?: return@forEach
            item(key = status.name) {
                Text(
                    "${stringResource(sectionTitle(status))} · ${section.size}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
                )
            }
            items(section, key = { it.packageName }) { app ->
                val expanded = expandedApp == app.packageName
                Column {
                    AppRow(app, onClick = { expandedApp = if (expanded) null else app.packageName })
                    if (expanded) AppDetails(app, state.dynamicTones, actions)
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: AppSound, onClick: () -> Unit) {
    ListItem(
        leadingContent = { AppIcon(app.packageName) },
        headlineContent = { Text(app.label) },
        supportingContent = { Text(appSummary(app)) },
        trailingContent = { StatusBadge(app.status) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun AppDetails(app: AppSound, dynamicTones: List<Tone>, actions: SoundsActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(vertical = 8.dp),
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (app.canChangeSound) {
                SoundButtons(app, dynamicTones, actions)
            }
            if (app.hasRule) {
                TextButton(onClick = { actions.reset(app) }) { Text(stringResource(R.string.sounds_reset)) }
            }
            TextButton(onClick = { actions.openAppSettings(app) }) {
                Text(stringResource(R.string.sounds_system_settings))
            }
        }
        app.channels.forEach { channel ->
            ListItem(
                headlineContent = { Text(channel.name, style = MaterialTheme.typography.bodyMedium) },
                supportingContent = channelSummary(channel)?.let { { Text(it) } },
                trailingContent = { StatusBadge(channel.status) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { actions.openChannelSettings(app, channel) },
            )
        }
    }
}

@Composable
private fun SoundButtons(app: AppSound, dynamicTones: List<Tone>, actions: SoundsActions) {
    var tonesOpen by rememberSaveable { mutableStateOf(false) }
    var vibrationOpen by rememberSaveable { mutableStateOf(false) }

    FilledTonalButton(onClick = { actions.pickSound(app) }) { Text(stringResource(R.string.sounds_pick)) }
    if (dynamicTones.isNotEmpty()) {
        FilledTonalButton(onClick = { tonesOpen = true }) { Text(stringResource(R.string.sounds_dynamic)) }
    }
    FilledTonalButton(onClick = { actions.pickFile(app) }) { Text(stringResource(R.string.sounds_pick_file)) }
    FilledTonalButton(onClick = { vibrationOpen = true }) {
        val vibration = app.vibration?.let { stringResource(it.title) }
        Text(listOfNotNull(stringResource(R.string.sounds_vibration), vibration).joinToString(": "))
    }

    if (tonesOpen) {
        ChoiceDialog(
            title = stringResource(R.string.sounds_dynamic),
            options = dynamicTones,
            initial = null,
            label = { it.title },
            onPreview = actions.previewTone,
            onConfirm = {
                actions.stopPreview()
                actions.setTone(app, it)
                tonesOpen = false
            },
            onDismiss = {
                actions.stopPreview()
                tonesOpen = false
            },
        )
    }
    if (vibrationOpen) {
        ChoiceDialog(
            title = stringResource(R.string.sounds_vibration),
            options = VibrationStyle.entries,
            initial = app.vibration,
            label = { stringResource(it.title) },
            onPreview = actions.previewVibration,
            onConfirm = {
                actions.stopPreview()
                actions.setVibration(app, it)
                vibrationOpen = false
            },
            onDismiss = {
                actions.stopPreview()
                vibrationOpen = false
            },
        )
    }
}

@Composable
private fun AppIcon(packageName: String) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toBitmap(ICON_PX, ICON_PX).asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.size(40.dp)) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
    }
}

@Composable
private fun StatusBadge(status: SoundStatus) {
    val colors = MaterialTheme.colorScheme
    val (background, content) = when (status) {
        SoundStatus.CUSTOM -> colors.primary to colors.onPrimary
        SoundStatus.DEFAULT -> colors.secondaryContainer to colors.onSecondaryContainer
        SoundStatus.SILENT -> colors.surfaceContainerHighest to colors.onSurfaceVariant
        SoundStatus.OFF -> colors.errorContainer to colors.onErrorContainer
    }
    Surface(color = background, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            stringResource(badgeText(status)),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun appSummary(app: AppSound): String {
    val audible = app.audibleChannels
    val custom = audible.filter { it.status == SoundStatus.CUSTOM }
    val commonTitle = custom.map { it.soundTitle }.distinct().singleOrNull()
    return when {
        !app.notificationsEnabled -> stringResource(R.string.sounds_app_off)
        app.status == SoundStatus.CUSTOM && custom.size < audible.size ->
            stringResource(R.string.sounds_app_partly_custom, custom.size, audible.size)
        app.status == SoundStatus.CUSTOM -> commonTitle ?: stringResource(R.string.sounds_app_own)
        else -> pluralStringResource(R.plurals.sounds_channels, app.channels.size, app.channels.size)
    }
}

@Composable
private fun channelSummary(channel: ChannelSound): String? {
    val sound = if (channel.status == SoundStatus.CUSTOM) {
        channel.soundTitle ?: stringResource(R.string.sounds_channel_own)
    } else {
        null
    }
    val call = if (channel.isCall) stringResource(R.string.sounds_channel_call) else null
    return listOfNotNull(call, sound).joinToString(" · ").ifEmpty { null }
}

@StringRes
private fun sectionTitle(status: SoundStatus) = when (status) {
    SoundStatus.CUSTOM -> R.string.sounds_section_custom
    SoundStatus.DEFAULT -> R.string.sounds_section_default
    SoundStatus.SILENT -> R.string.sounds_section_silent
    SoundStatus.OFF -> R.string.sounds_section_off
}

@StringRes
private fun badgeText(status: SoundStatus) = when (status) {
    SoundStatus.CUSTOM -> R.string.sounds_badge_custom
    SoundStatus.DEFAULT -> R.string.sounds_badge_default
    SoundStatus.SILENT -> R.string.sounds_badge_silent
    SoundStatus.OFF -> R.string.sounds_badge_off
}

private const val ICON_PX = 120

@Preview
@Composable
private fun SoundsScreenPreview() {
    fun channel(name: String, status: SoundStatus, title: String? = null) =
        ChannelSound(name, name, status, title, isCall = false)

    fun app(label: String, enabled: Boolean, vararg channels: ChannelSound) =
        AppSound(label, label, enabled, hasRule = false, vibration = null, canChangeSound = true, channels.toList())

    MaterialTheme {
        SoundsScreen(
            SoundsState.Ready(
                listOf(
                    app("Telegram", true, channel("Чаты", SoundStatus.CUSTOM, "Pixie Dust")),
                    app("Банк", true, channel("Операции", SoundStatus.DEFAULT)),
                    app("Музыка", true, channel("Плеер", SoundStatus.SILENT)),
                    app("Игра", false, channel("Акции", SoundStatus.OFF)),
                ),
                dynamicTones = emptyList(),
            ),
            SoundsActions({}, {}, {}, {}, { _, _ -> }, {}, { _, _ -> }, {}, {}, {}, {}, { _, _ -> }),
        )
    }
}

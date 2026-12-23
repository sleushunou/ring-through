package com.sl.ringthrough.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.sl.ringthrough.AudibilityProblem
import com.sl.ringthrough.CallRule
import com.sl.ringthrough.R

data class SetupState(
    val listenerGranted: Boolean,
    val listenerConnected: Boolean,
    val dndAccessGranted: Boolean,
    val contactsGranted: Boolean,
    val notificationsGranted: Boolean,
    val batteryUnrestricted: Boolean,
    val backgroundRestricted: Boolean,
    val unusedAppExempt: Boolean,
    val dndOn: Boolean,
    val rule: CallRule,
    val problem: AudibilityProblem?,
)

class SetupActions(
    val openListenerSettings: () -> Unit,
    val restartListener: () -> Unit,
    val openDndAccessSettings: () -> Unit,
    val requestContacts: () -> Unit,
    val requestNotifications: () -> Unit,
    val openDndSettings: () -> Unit,
    val requestBatteryUnrestricted: () -> Unit,
    val openUnusedAppSettings: () -> Unit,
    val openAppSettings: () -> Unit,
    val openSounds: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(state: SetupState, actions: SetupActions) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(title = { Text(stringResource(R.string.app_name)) }, scrollBehavior = scrollBehavior)
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.app_summary),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.problem?.let { WarningCard(it) }
            DndCard(state, actions.openDndSettings)
            SoundsCard(actions.openSounds)
            AccessCard(state, actions)
            BackgroundCard(state, actions)
        }
    }
}

@Composable
private fun WarningCard(problem: AudibilityProblem) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.warning_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(problem.message), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun DndCard(state: SetupState, openDndSettings: () -> Unit) {
    SectionCard(R.string.section_dnd) {
        ListItem(
            headlineContent = { Text(stringResource(if (state.dndOn) R.string.dnd_state_on else R.string.dnd_state_off)) },
            supportingContent = {
                Text(stringResource(R.string.dnd_rule_label) + ": " + stringResource(ruleText(state.rule)))
            },
            trailingContent = { TextButton(onClick = openDndSettings) { Text(stringResource(R.string.dnd_open_settings)) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
private fun SoundsCard(openSounds: () -> Unit) {
    SectionCard(R.string.section_sounds) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.sounds_open_title)) },
            supportingContent = { Text(stringResource(R.string.sounds_open_hint)) },
            trailingContent = { TextButton(onClick = openSounds) { Text(stringResource(R.string.sounds_open)) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
private fun AccessCard(state: SetupState, actions: SetupActions) {
    SectionCard(R.string.section_access) {
        val listenerStopped = state.listenerGranted && !state.listenerConnected
        AccessRow(
            title = R.string.access_listener,
            hint = if (listenerStopped) R.string.access_listener_stopped else R.string.access_listener_hint,
            granted = state.listenerGranted && state.listenerConnected,
            onGrant = if (listenerStopped) actions.restartListener else actions.openListenerSettings,
            action = if (listenerStopped) R.string.access_restart else R.string.access_grant,
        )
        HorizontalDivider()
        AccessRow(R.string.access_dnd, R.string.access_dnd_hint, state.dndAccessGranted, actions.openDndAccessSettings)
        HorizontalDivider()
        AccessRow(R.string.access_contacts, R.string.access_contacts_hint, state.contactsGranted, actions.requestContacts)
        HorizontalDivider()
        AccessRow(
            R.string.access_notifications,
            R.string.access_notifications_hint,
            state.notificationsGranted,
            actions.requestNotifications,
        )
    }
}

@Composable
private fun BackgroundCard(state: SetupState, actions: SetupActions) {
    SectionCard(R.string.section_background) {
        AccessRow(
            R.string.background_battery,
            R.string.background_battery_hint,
            state.batteryUnrestricted,
            actions.requestBatteryUnrestricted,
        )
        HorizontalDivider()
        AccessRow(
            R.string.background_unused,
            R.string.background_unused_hint,
            state.unusedAppExempt,
            actions.openUnusedAppSettings,
        )
        HorizontalDivider()
        // Auto-launch has no public API to read, so only an explicit background restriction can be shown.
        ListItem(
            headlineContent = { Text(stringResource(R.string.background_app_settings)) },
            supportingContent = {
                if (state.backgroundRestricted) {
                    Text(stringResource(R.string.background_restricted_hint), color = MaterialTheme.colorScheme.error)
                } else {
                    Text(stringResource(R.string.background_app_settings_hint))
                }
            },
            trailingContent = {
                if (state.backgroundRestricted) {
                    FilledTonalButton(onClick = actions.openAppSettings) {
                        Text(stringResource(R.string.background_allow))
                    }
                } else {
                    TextButton(onClick = actions.openAppSettings) { Text(stringResource(R.string.background_open)) }
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
private fun AccessRow(
    @StringRes title: Int,
    @StringRes hint: Int,
    granted: Boolean,
    onGrant: () -> Unit,
    @StringRes action: Int = R.string.access_grant,
) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(hint)) },
        trailingContent = {
            if (granted) {
                Text(
                    stringResource(R.string.access_granted),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
            } else {
                FilledTonalButton(onClick = onGrant) { Text(stringResource(action)) }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun SectionCard(@StringRes title: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(PaddingValues(vertical = 4.dp))) { content() }
        }
    }
}

@StringRes
private fun ruleText(rule: CallRule) = when (rule) {
    CallRule.NONE -> R.string.dnd_rule_none
    CallRule.ANYONE -> R.string.dnd_rule_anyone
    CallRule.CONTACTS -> R.string.dnd_rule_contacts
    CallRule.STARRED -> R.string.dnd_rule_starred
    CallRule.UNKNOWN -> R.string.dnd_rule_unknown
}

@Preview
@Composable
private fun SetupScreenPreview() {
    MaterialTheme {
        SetupScreen(
            SetupState(
                listenerGranted = true,
                listenerConnected = false,
                dndAccessGranted = true,
                contactsGranted = false,
                notificationsGranted = true,
                batteryUnrestricted = false,
                backgroundRestricted = true,
                unusedAppExempt = false,
                dndOn = true,
                rule = CallRule.STARRED,
                problem = AudibilityProblem.ALARMS_BLOCKED,
            ),
            SetupActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
        )
    }
}

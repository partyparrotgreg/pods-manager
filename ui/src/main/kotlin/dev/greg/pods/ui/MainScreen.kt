package dev.greg.pods.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.greg.pods.proto.aap.Aap
import dev.greg.pods.proto.model.AudioLink
import dev.greg.pods.proto.model.LidState
import dev.greg.pods.proto.model.ListeningMode
import dev.greg.pods.proto.model.PodModel
import dev.greg.pods.proto.model.PodsState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: PodsState,
    scanError: String?,
    audioLink: AudioLink,
    connectSeconds: Float?,
    popupEnabled: Boolean,
    overlayAllowed: Boolean,
    autoConnect: Boolean,
    assistantLeft: Boolean,
    assistantRight: Boolean,
    headGestures: Boolean,
    voiceModeTap: Boolean,
    lockedModelCode: Int?,
    onConnect: () -> Unit,
    onListeningMode: (ListeningMode) -> Unit,
    onSwitch: (settingId: Int, on: Boolean) -> Unit,
    onHoldAssistant: (leftPod: Boolean, on: Boolean) -> Unit,
    onHeadGesturesChange: (Boolean) -> Unit,
    onVoiceModeTapSettings: () -> Unit,
    onPopupEnabledChange: (Boolean) -> Unit,
    onAllowOverlay: () -> Unit,
    onAutoConnectChange: (Boolean) -> Unit,
    onLockModel: (Int?) -> Unit,
) {
    Scaffold(topBar = { TopAppBar(title = { Text("Pods") }) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(
                text = statusLine(state, scanError),
                style = MaterialTheme.typography.titleMedium,
                color = if (scanError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            PodsHero(state)
            if (state.nearby) {
                ConnectButton(audioLink, onConnect, Modifier.align(Alignment.CenterHorizontally))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ListeningModePicker(state.listeningMode, enabled = state.control, onSelect = onListeningMode)
                Text(
                    text = when {
                        !state.control -> "Noise control works once the pods are connected to this phone"
                        state.leftInEar != state.rightInEar && state.isOn(Aap.SETTING_ONE_POD_ANC) == false ->
                            "With one pod in, the pods stay in Transparency. Turn on one-pod noise cancelling below"
                        connectSeconds != null -> "Connected in %.1f s".format(connectSeconds)
                        else -> "Connected"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ElevatedCard {
                SettingSwitch(
                    state, Aap.SETTING_CONVERSATIONAL_AWARENESS, onSwitch,
                    title = "Conversational Awareness",
                    description = "Lowers media and lets voices in when you start talking",
                )
                SettingSwitch(
                    state, Aap.SETTING_ONE_POD_ANC, onSwitch,
                    title = "Noise cancelling with one pod",
                    description = "Keeps noise cancelling on when only one pod is in your ear",
                )
                SettingSwitch(
                    state, Aap.SETTING_VOLUME_SWIPE, onSwitch,
                    title = "Volume swipe",
                    description = "Swipe up or down on the stem to change the volume",
                )
            }
            ElevatedCard {
                HoldSwitch("Assistant on left stem", assistantLeft) { onHoldAssistant(true, it) }
                HoldSwitch("Assistant on right stem", assistantRight) { onHoldAssistant(false, it) }
                ListItem(
                    headlineContent = { Text("Start Claude voice mode") },
                    supportingContent = {
                        Text(
                            if (voiceModeTap) {
                                "With Claude as the assistant, the stem opens it and presses Voice Mode for you"
                            } else {
                                "Off: the stem opens a blank Claude chat. Turn on the Pods accessibility service"
                            },
                        )
                    },
                    trailingContent = {
                        TextButton(onClick = onVoiceModeTapSettings) { Text(if (voiceModeTap) "Manage" else "Turn on") }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                ListItem(
                    headlineContent = { Text("Head gestures for calls") },
                    supportingContent = { Text("While the phone rings, nod to answer or shake your head to decline") },
                    trailingContent = { Switch(checked = headGestures, onCheckedChange = onHeadGesturesChange) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            ElevatedCard {
                ListItem(
                    headlineContent = { Text("Case-open popup") },
                    supportingContent = { Text("Show batteries over other apps when the case opens") },
                    trailingContent = { Switch(checked = popupEnabled, onCheckedChange = onPopupEnabledChange) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                if (popupEnabled && !overlayAllowed) {
                    ListItem(
                        headlineContent = { Text("Popup needs permission") },
                        supportingContent = {
                            Text("Allow display over other apps. Until then you get a notification instead")
                        },
                        trailingContent = { TextButton(onClick = onAllowOverlay) { Text("Allow") } },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
                ListItem(
                    headlineContent = { Text("Connect when the case opens") },
                    supportingContent = { Text("Pulls the pods to this phone without a tap, even from a Mac or iPad") },
                    trailingContent = { Switch(checked = autoConnect, onCheckedChange = onAutoConnectChange) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
                ModelLockItem(state.modelCode.takeIf { state.nearby }, lockedModelCode, onLockModel)
            }
        }
    }
}

/** Press and hold on one stem: voice assistant when on, noise control when off. */
@Composable
private fun HoldSwitch(title: String, assistant: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Text(if (assistant) "Press and hold opens the phone's assistant" else "Press and hold switches noise control")
        },
        trailingContent = { Switch(checked = assistant, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** A switch for one on/off pod setting. Disabled, with the reason, while the pods are not connected. */
@Composable
private fun SettingSwitch(
    state: PodsState,
    settingId: Int,
    onSwitch: (Int, Boolean) -> Unit,
    title: String,
    description: String,
) {
    val value = state.isOn(settingId)
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Text(
                when {
                    !state.control -> "Needs the pods connected to this phone"
                    value == null -> "Not reported by these pods"
                    else -> description
                },
            )
        },
        trailingContent = {
            Switch(
                checked = value == true,
                onCheckedChange = { onSwitch(settingId, it) },
                enabled = state.control && value != null,
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun ModelLockItem(seenModelCode: Int?, lockedModelCode: Int?, onLockModel: (Int?) -> Unit) {
    val colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    when {
        lockedModelCode != null -> ListItem(
            headlineContent = { Text("Locked to ${modelName(lockedModelCode)}") },
            supportingContent = { Text("Other AirPods models nearby are ignored") },
            trailingContent = { TextButton(onClick = { onLockModel(null) }) { Text("Unlock") } },
            colors = colors,
        )
        seenModelCode != null -> ListItem(
            headlineContent = { Text("Showing ${modelName(seenModelCode)}") },
            supportingContent = { Text("If these are yours, lock to this model so other models are ignored") },
            trailingContent = { TextButton(onClick = { onLockModel(seenModelCode) }) { Text("Lock") } },
            colors = colors,
        )
        else -> ListItem(
            headlineContent = { Text("Any model") },
            supportingContent = { Text("Open the case near the phone to choose your model") },
            colors = colors,
        )
    }
}

/** Shown until the Bluetooth permission is granted. */
@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Find your pods", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Battery and case state come from Bluetooth broadcasts. The app needs the Nearby devices " +
                    "permission to scan for them, and notifications to keep running in the background.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onGrant) { Text("Allow") }
        }
    }
}

private fun modelName(code: Int): String {
    val model = PodModel.fromCode(code)
    return if (model == PodModel.UNKNOWN) "model 0x%04X".format(code) else model.label
}

private fun statusLine(state: PodsState, scanError: String?): String {
    // The model comes from BLE; a control connection can be up before any broadcast is seen.
    val name = state.modelCode?.let(::modelName) ?: "AirPods"
    return when {
        scanError != null && !state.control -> scanError
        !state.nearby && state.modelCode == null -> "Looking for pods…"
        !state.nearby -> "Not nearby · last known levels"
        state.leftInEar && state.rightInEar -> "$name · both in ear"
        state.leftInEar -> "$name · left in ear"
        state.rightInEar -> "$name · right in ear"
        state.lid == LidState.OPEN -> "$name · case open"
        state.lid == LidState.CLOSED -> "$name · case closed"
        else -> name
    }
}

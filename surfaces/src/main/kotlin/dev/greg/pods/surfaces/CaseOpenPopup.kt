package dev.greg.pods.surfaces

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.greg.pods.data.PodsPrefs
import dev.greg.pods.proto.model.LidState
import dev.greg.pods.proto.model.PodsState
import dev.greg.pods.service.PodsConnector
import dev.greg.pods.service.PodsRepository
import dev.greg.pods.service.PodsService
import dev.greg.pods.service.PodsSurface
import dev.greg.pods.ui.ConnectButton
import dev.greg.pods.ui.ListeningModePicker
import dev.greg.pods.ui.PodsHero
import dev.greg.pods.ui.theme.PodsTheme
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Shows the batteries once each time the case lid opens. Uses an overlay window when the
 * "display over other apps" permission is granted, otherwise a heads-up notification.
 */
class CaseOpenPopup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: PodsRepository,
    private val connector: PodsConnector,
    private val prefs: PodsPrefs,
) : PodsSurface {

    private val overlay = OverlayHost(context)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private var notificationShown = false

    override fun attach(scope: CoroutineScope, state: StateFlow<PodsState>) {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_POPUP, "Case opened", NotificationManager.IMPORTANCE_HIGH),
        )
        scope.launch {
            // Re-armed only by a closed lid or by the pods leaving, so one lid-open shows one popup.
            var armed = true
            try {
                combine(state, prefs.popupEnabled, ::Pair).collect { (pods, enabled) ->
                    val worn = pods.leftInEar || pods.rightInEar
                    when {
                        !enabled || !pods.nearby || pods.lid == LidState.CLOSED || worn -> {
                            dismiss()
                            if (!pods.nearby || pods.lid == LidState.CLOSED) armed = true
                        }
                        pods.lid == LidState.OPEN && armed && !keyguard.isKeyguardLocked -> {
                            armed = false
                            show(state)
                        }
                    }
                    if (notificationShown) notifications.notify(POPUP_NOTIFICATION_ID, popupNotification(pods))
                }
            } finally {
                dismiss()
            }
        }
    }

    private fun show(state: StateFlow<PodsState>) {
        if (Settings.canDrawOverlays(context)) {
            repository.setPopupVisible(true)
            overlay.show { PodsTheme { CaseOpenSheet(state, connector, repository, onDismiss = ::dismiss) } }
        } else {
            notificationShown = true
            notifications.notify(POPUP_NOTIFICATION_ID, popupNotification(state.value))
        }
    }

    private fun dismiss() {
        overlay.dismiss()
        repository.setPopupVisible(false)
        if (notificationShown) {
            notificationShown = false
            notifications.cancel(POPUP_NOTIFICATION_ID)
        }
    }

    private fun popupNotification(state: PodsState): Notification =
        Notification.Builder(context, CHANNEL_POPUP)
            .setSmallIcon(dev.greg.pods.service.R.drawable.ic_pods)
            .setContentTitle(state.model?.label ?: "Pods")
            .setContentText(PodsService.batteryLine(state))
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(15_000)
            .build()

    private companion object {
        const val CHANNEL_POPUP = "case_open"
        const val POPUP_NOTIFICATION_ID = 2
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CaseOpenSheet(
    stateFlow: StateFlow<PodsState>,
    connector: PodsConnector,
    repository: PodsRepository,
    onDismiss: () -> Unit,
) {
    val state by stateFlow.collectAsStateWithLifecycle()
    val link by connector.link.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    // Vertical offset in px: starts off-screen, springs to 0, follows the finger on drag.
    val offset = remember { Animatable(1_000f) }
    LaunchedEffect(Unit) { offset.animateTo(0f, spring) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .offset { IntOffset(0, offset.value.roundToInt()) }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (offset.value > size.height / 3) onDismiss()
                        else scope.launch { offset.animateTo(0f, spring) }
                    },
                    onVerticalDrag = { _, dragAmount ->
                        scope.launch { offset.snapTo((offset.value + dragAmount).coerceAtLeast(0f)) }
                    },
                )
            },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        shadowElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier.navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.padding(vertical = 12.dp).size(width = 32.dp, height = 4.dp)) {
                Surface(Modifier.matchParentSize(), CircleShape, MaterialTheme.colorScheme.outline) {}
            }
            Text(
                text = state.model?.label ?: "Pods",
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier.padding(bottom = 20.dp),
            )
            PodsHero(state)
            ConnectButton(link, onConnect = { connector.connect() }, Modifier.padding(top = 20.dp))
            if (state.control) {
                ListeningModePicker(
                    selected = state.listeningMode,
                    enabled = true,
                    onSelect = { repository.setListeningMode(it) },
                    modifier = Modifier.padding(top = 20.dp),
                )
            }
        }
    }
}

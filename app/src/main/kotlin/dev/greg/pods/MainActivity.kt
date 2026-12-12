package dev.greg.pods

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.greg.pods.data.PodsPrefs
import dev.greg.pods.proto.model.AudioLink
import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.LidState
import dev.greg.pods.proto.model.ListeningMode
import dev.greg.pods.proto.model.PodsState
import dev.greg.pods.service.PodsConnector
import dev.greg.pods.service.PodsRepository
import dev.greg.pods.service.PodsService
import dev.greg.pods.service.VoiceModeTapService
import dev.greg.pods.ui.MainScreen
import dev.greg.pods.ui.PermissionScreen
import dev.greg.pods.ui.theme.PodsTheme
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var repository: PodsRepository
    @Inject lateinit var prefs: PodsPrefs
    @Inject lateinit var connector: PodsConnector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (isDebuggable && intent.getBooleanExtra("headprobe", false)) {
            // Debug only: `--ez headprobe true` logs a few seconds of head-tracking samples.
            lifecycleScope.launch { repository.probeHeadTracking(intent.getBooleanExtra("alt", false), intent.getLongExtra("probems", 8_000)) }
        }
        setContent {
            PodsTheme {
                var canScan by remember { mutableStateOf(hasScanPermission()) }
                val permissions = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) {
                    canScan = hasScanPermission()
                    connector.start()
                }

                if (isDemo) {
                    // Debug builds only: `adb shell am start -n dev.greg.pods/.MainActivity --ez demo true`
                    // renders sample data, for design work on an emulator (which has no Bluetooth).
                    MainScreen(DEMO_STATE, null, AudioLink.CONNECTED, 1.8f, true, true, true, false, true, false, true, 0x2720, {}, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}, {})
                    return@PodsTheme
                }
                if (!canScan) {
                    PermissionScreen(onGrant = { permissions.launch(RUNTIME_PERMISSIONS) })
                    return@PodsTheme
                }
                LaunchedEffect(Unit) {
                    PodsService.start(this@MainActivity)
                    // Added after first release of the permission screen; same group, so no second dialog.
                    if (RUNTIME_PERMISSIONS.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
                        permissions.launch(RUNTIME_PERMISSIONS)
                    }
                }

                val scope = rememberCoroutineScope()
                val state by repository.state.collectAsStateWithLifecycle()
                val scanError by repository.scanError.collectAsStateWithLifecycle()
                val audioLink by connector.link.collectAsStateWithLifecycle()
                val connectMillis by connector.lastConnectMillis.collectAsStateWithLifecycle()
                val popupEnabled by prefs.popupEnabled.collectAsStateWithLifecycle(initialValue = true)
                val autoConnect by prefs.autoConnect.collectAsStateWithLifecycle(initialValue = false)
                val assistantLeft by prefs.assistantLeft.collectAsStateWithLifecycle(initialValue = false)
                val assistantRight by prefs.assistantRight.collectAsStateWithLifecycle(initialValue = false)
                val headGestures by prefs.headGestures.collectAsStateWithLifecycle(initialValue = false)
                // The switch only goes on once both call permissions are granted.
                val callPermissions = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) { result -> if (result.values.all { it }) scope.launch { prefs.setHeadGestures(true) } }
                val lockedModel by prefs.lockedModelCode.collectAsStateWithLifecycle(initialValue = null)
                MainScreen(
                    state = state,
                    scanError = scanError,
                    audioLink = audioLink,
                    connectSeconds = connectMillis?.let { it / 1000f },
                    popupEnabled = popupEnabled,
                    overlayAllowed = overlayAllowed,
                    autoConnect = autoConnect,
                    assistantLeft = assistantLeft,
                    assistantRight = assistantRight,
                    headGestures = headGestures,
                    voiceModeTap = voiceModeTap,
                    lockedModelCode = lockedModel,
                    onConnect = { connector.connect() },
                    onListeningMode = { repository.setListeningMode(it) },
                    onSwitch = { id, on -> repository.setSwitch(id, on) },
                    onHeadGesturesChange = { on ->
                        if (on) callPermissions.launch(CALL_PERMISSIONS) else scope.launch { prefs.setHeadGestures(false) }
                    },
                    onVoiceModeTapSettings = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    onHoldAssistant = { leftPod, on -> scope.launch { prefs.setAssistant(leftPod, on) } },
                    onPopupEnabledChange = { enabled ->
                        scope.launch { prefs.setPopupEnabled(enabled) }
                        if (enabled && !overlayAllowed) requestOverlayPermission()
                    },
                    onAllowOverlay = ::requestOverlayPermission,
                    onAutoConnectChange = { scope.launch { prefs.setAutoConnect(it) } },
                    onLockModel = { code -> scope.launch { prefs.setLockedModelCode(code) } },
                )
            }
        }
    }

    /** Re-read on every start: the permission is granted on a system settings screen. */
    private var overlayAllowed by mutableStateOf(false)
    private var voiceModeTap by mutableStateOf(false)

    override fun onStart() {
        super.onStart()
        overlayAllowed = Settings.canDrawOverlays(this)
        voiceModeTap = VoiceModeTapService.isEnabled(this)
        repository.setAppVisible(true)
    }

    override fun onStop() {
        repository.setAppVisible(false)
        super.onStop()
    }

    private val isDebuggable: Boolean
        get() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private val isDemo: Boolean
        get() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && intent.getBooleanExtra("demo", false)

    private fun hasScanPermission() =
        checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED

    private fun requestOverlayPermission() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private companion object {
        val DEMO_STATE = PodsState(
            nearby = true,
            modelCode = 0x2720,
            left = Battery(80, charging = true),
            right = Battery(90, charging = false),
            rightInEar = true,
            case = Battery(20, charging = false),
            lid = LidState.OPEN,
            control = true,
            listeningMode = ListeningMode.ADAPTIVE,
            settings = mapOf(0x28 to 1, 0x1B to 2, 0x25 to 1),
        )
        val CALL_PERMISSIONS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
        val RUNTIME_PERMISSIONS = buildList {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }
}

package dev.greg.pods.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import dev.greg.pods.data.PodsPrefs
import dev.greg.pods.proto.aap.HeadGesture
import dev.greg.pods.proto.model.AudioLink
import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.LidState
import dev.greg.pods.proto.model.PodsState
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Foreground service that scans for the pods and hosts the system surfaces. */
@AndroidEntryPoint
class PodsService : Service() {

    @Inject lateinit var repository: PodsRepository
    @Inject lateinit var connector: PodsConnector
    @Inject lateinit var prefs: PodsPrefs
    @Inject lateinit var surfaces: Set<@JvmSuppressWildcards PodsSurface>

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            repository.setScreenOn(intent.action == Intent.ACTION_SCREEN_ON)
        }
    }

    private val ringing = MutableStateFlow(false)
    private var callCallback: TelephonyCallback? = null

    private fun watchCalls() {
        if (callCallback != null) return
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
        val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                ringing.value = state == TelephonyManager.CALL_STATE_RINGING
            }
        }
        getSystemService(TelephonyManager::class.java).registerTelephonyCallback(mainExecutor, callback)
        callCallback = callback
    }

    /** Nod answers, shake declines. Both calls are deprecated but are the only ones open to a normal app. */
    @Suppress("DEPRECATION")
    private fun onHeadGesture(gesture: HeadGesture) {
        if (!ringing.value) return
        val telecom = getSystemService(TelecomManager::class.java)
        try {
            when (gesture) {
                HeadGesture.NOD -> telecom.acceptRingingCall()
                HeadGesture.SHAKE -> telecom.endCall()
            }
            Log.i(LOG_TAG, "Head gesture $gesture handled")
        } catch (e: SecurityException) {
            Log.w(LOG_TAG, "Head gesture $gesture not allowed: $e")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, "Pods status", NotificationManager.IMPORTANCE_LOW),
        )
        try {
            startForeground(
                NOTIFICATION_ID,
                statusNotification(repository.state.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: SecurityException) {
            // The connectedDevice type needs a granted Bluetooth permission.
            Log.w(LOG_TAG, "Cannot start foreground service: ${e.message}")
            stopSelf()
            return
        }

        connector.start()
        repository.setScreenOn(getSystemService(PowerManager::class.java).isInteractive)
        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
        )
        scope.launch { repository.run() }
        scope.launch {
            repository.state.map(::statusNotification).distinctUntilChanged(::sameContent).collect {
                notifications.notify(NOTIFICATION_ID, it)
            }
        }
        scope.launch {
            combine(
                repository.state.map { it.nearby && it.lid == LidState.OPEN }.distinctUntilChanged(),
                prefs.autoConnect,
                ::Pair,
            ).collect { (caseOpen, enabled) ->
                if (caseOpen && enabled && connector.link.value == AudioLink.DISCONNECTED) {
                    Log.i(LOG_TAG, "Case opened: connecting automatically")
                    connector.connect()
                }
            }
        }
        scope.launch {
            repository.assistantRequests.collect {
                AssistantLauncher.open(this@PodsService)
            }
        }
        scope.launch {
            // The call listener needs a permission that is only asked for when the switch goes on.
            prefs.headGestures.collect { enabled -> if (enabled) watchCalls() }
        }
        scope.launch {
            combine(prefs.headGestures, ringing, repository.state.map { it.control }.distinctUntilChanged()) { on, rings, control ->
                on && rings && control
            }.distinctUntilChanged().collectLatest { active ->
                if (!active) return@collectLatest
                Log.i(LOG_TAG, "Ringing: head gestures on")
                repository.setHeadTracking(true)
                try {
                    repository.headGestures.collect(::onHeadGesture)
                } finally {
                    repository.setHeadTracking(false)
                }
            }
        }
        surfaces.forEach { it.attach(scope, repository.state) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    private fun statusNotification(state: PodsState): Notification {
        val openApp = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        return Notification.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_pods)
            .setContentTitle(if (state.nearby) state.model?.label ?: "Pods" else "Pods not nearby")
            .setContentText(batteryLine(state))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun sameContent(a: Notification, b: Notification) =
        a.extras.getCharSequence(Notification.EXTRA_TITLE) == b.extras.getCharSequence(Notification.EXTRA_TITLE) &&
            a.extras.getCharSequence(Notification.EXTRA_TEXT) == b.extras.getCharSequence(Notification.EXTRA_TEXT)

    companion object {
        private const val CHANNEL_STATUS = "status"
        private const val NOTIFICATION_ID = 1

        /** Starts the service if the Bluetooth permission is granted. Returns whether it was started. */
        fun start(context: Context): Boolean {
            val granted = context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) context.startForegroundService(Intent(context, PodsService::class.java))
            return granted
        }

        fun batteryLine(state: PodsState): String {
            fun part(label: String, b: Battery) =
                b.percent?.let { "$label $it%" + if (b.charging) " ⚡" else "" }
            return listOfNotNull(part("L", state.left), part("R", state.right), part("Case", state.case))
                .joinToString("  ·  ")
                .ifEmpty { "Waiting for the pods" }
        }
    }
}

package dev.greg.pods.service

import android.bluetooth.BluetoothDevice
import android.os.SystemClock
import android.util.Log
import dev.greg.pods.aap.AapTransport
import dev.greg.pods.ble.BleScanner
import dev.greg.pods.data.PodsPrefs
import dev.greg.pods.proto.aap.Aap
import dev.greg.pods.proto.aap.AapMessage
import dev.greg.pods.proto.aap.HeadGesture
import dev.greg.pods.proto.aap.HeadGestureDetector
import dev.greg.pods.proto.aap.StemPressType
import dev.greg.pods.proto.ble.NearestPodsSelector
import dev.greg.pods.proto.model.ListeningMode
import dev.greg.pods.proto.model.PodsState
import dev.greg.pods.proto.state.PodsEvent
import dev.greg.pods.proto.state.reduce
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val LOG_TAG = "PODS"
private const val FAST_SCAN_LINGER_MILLIS = 20_000L

/** Owns the one [PodsState]. Everything else only reads [state]. */
@Singleton
class PodsRepository @Inject constructor(
    private val scanner: BleScanner,
    private val aap: AapTransport,
    private val connector: PodsConnector,
    private val prefs: PodsPrefs,
) {
    private val _state = MutableStateFlow(PodsState())
    val state: StateFlow<PodsState> = _state.asStateFlow()

    /** Why scanning is not working right now, or null. Shown in the UI. */
    private val _scanError = MutableStateFlow<String?>(null)
    val scanError: StateFlow<String?> = _scanError.asStateFlow()

    private val appVisible = MutableStateFlow(false)
    private val popupVisible = MutableStateFlow(false)
    private val screenOn = MutableStateFlow(true)

    fun setAppVisible(visible: Boolean) { appVisible.value = visible }
    fun setPopupVisible(visible: Boolean) { popupVisible.value = visible }
    fun setScreenOn(on: Boolean) { screenOn.value = on }

    /**
     * Fast scanning costs battery, so it runs only while our UI is showing, or while the pods
     * are nearby with the screen on. Low-power mode listens about a tenth of the time, which
     * makes state changes show up many seconds late.
     */
    private val wantsFastScan: Flow<Boolean> = combine(
        appVisible, popupVisible, screenOn, _state.map { it.nearby },
    ) { app, popup, screen, nearby -> app || popup || (screen && nearby) }.distinctUntilChanged()

    /** The write queue of the live control session, or null when not connected. */
    @Volatile private var outgoing: Channel<ByteArray>? = null

    /** Returns false when the control channel is down and nothing was sent. */
    fun setListeningMode(mode: ListeningMode): Boolean = Aap.listeningModeSequence(mode).all(::send)

    /** Emits each time a long press on an assistant stem asks for the phone's assistant. */
    private val _assistantRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val assistantRequests: SharedFlow<Unit> = _assistantRequests.asSharedFlow()

    /** Which stems (left, right) open the assistant; null until the preferences are read. */
    @Volatile private var assistantStems: Pair<Boolean, Boolean>? = null

    /**
     * With raw long presses on, the pods stop acting on a long press and report it instead, on
     * both stems. So the app then does the noise-control switch itself for a stem that is not
     * set to the assistant.
     */
    private fun onStemPress(press: AapMessage.StemPress) {
        if (press.type != StemPressType.LONG) return
        val (left, right) = assistantStems ?: return
        if (if (press.leftPod) left else right) {
            _assistantRequests.tryEmit(Unit)
        } else {
            val cycle = listOf(ListeningMode.NOISE_CANCELLATION, ListeningMode.TRANSPARENCY, ListeningMode.ADAPTIVE)
            setListeningMode(cycle[(cycle.indexOf(state.value.listeningMode) + 1) % cycle.size])
        }
    }

    private fun rawGesturesPacket(stems: Pair<Boolean, Boolean>): ByteArray =
        Aap.setSetting(Aap.SETTING_RAW_GESTURES, if (stems.first || stems.second) Aap.RAW_GESTURE_LONG_PRESS else 0)

    /** Gestures seen while head tracking is on; see [setHeadTracking]. */
    private val _headGestures = MutableSharedFlow<HeadGesture>(extraBufferCapacity = 1)
    val headGestures: SharedFlow<HeadGesture> = _headGestures.asSharedFlow()

    @Volatile private var gestureDetector: HeadGestureDetector? = null

    /** Starts or stops the pods' motion stream. It costs pod battery, so keep it on only while needed. */
    fun setHeadTracking(on: Boolean): Boolean {
        gestureDetector = if (on) HeadGestureDetector() else null
        return send(if (on) Aap.START_HEAD_TRACKING_ALT else Aap.STOP_HEAD_TRACKING_ALT)
    }

    /** Debug probe: streams head-tracking samples to the log for [millis], then stops the stream. */
    suspend fun probeHeadTracking(alternate: Boolean = false, millis: Long = 8_000) {
        Log.i(LOG_TAG, "Head tracking probe: waiting for the control channel")
        if (withTimeoutOrNull(15_000) { state.first { it.control } } == null) {
            Log.w(LOG_TAG, "Head tracking probe: no control channel, giving up")
            return
        }
        delay(2_000)
        Log.i(LOG_TAG, "Head tracking probe: start sent=${send(if (alternate) Aap.START_HEAD_TRACKING_ALT else Aap.START_HEAD_TRACKING)}")
        delay(millis)
        Log.i(LOG_TAG, "Head tracking probe: stop sent=${send(if (alternate) Aap.STOP_HEAD_TRACKING_ALT else Aap.STOP_HEAD_TRACKING)}")
    }

    /** Flips an on/off setting. The switch moves at once; the pods' own report then confirms it. */
    fun setSwitch(settingId: Int, on: Boolean): Boolean {
        val value = if (on) Aap.ON else Aap.OFF
        val sent = send(Aap.setSetting(settingId, value))
        if (sent) {
            val echo = AapMessage.Setting(settingId, value)
            _state.update { reduce(it, PodsEvent.Aap(echo, System.currentTimeMillis())) }
        }
        return sent
    }

    private fun send(packet: ByteArray): Boolean = outgoing?.trySend(packet)?.isSuccess == true

    /** Keeps a control session open for as long as [device] has audio connected to this phone. */
    private suspend fun runControl(device: BluetoothDevice) {
        var backoff = 1_000L
        while (true) {
            val queue = Channel<ByteArray>(Channel.BUFFERED)
            queue.trySend(Aap.HANDSHAKE)
            queue.trySend(Aap.SET_FEATURE_FLAGS)
            queue.trySend(Aap.REQUEST_NOTIFICATIONS)
            try {
                aap.session(device, queue).collect { packet ->
                    if (outgoing == null) {
                        outgoing = queue
                        backoff = 1_000L
                        _state.update { reduce(it, PodsEvent.Control(true, System.currentTimeMillis())) }
                        // The pods do not keep this for a host they reconnect to, so it is sent each time.
                        assistantStems?.takeIf { it.first || it.second }?.let { send(rawGesturesPacket(it)) }
                    }
                    val message = Aap.parse(packet)
                    if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                        Log.d(LOG_TAG, "aap < ${packet.joinToString(" ") { "%02x".format(it) }} = $message")
                    }
                    if (message is AapMessage.StemPress) onStemPress(message)
                    if (message is AapMessage.HeadMotion) {
                        gestureDetector?.feed(message, SystemClock.elapsedRealtime())?.let(_headGestures::tryEmit)
                    }
                    if (message != null) {
                        _state.update { reduce(it, PodsEvent.Aap(message, System.currentTimeMillis())) }
                    }
                }
            } catch (e: IOException) {
                Log.w(LOG_TAG, "AAP session ended: ${e.message}")
            } finally {
                outgoing = null
                queue.close()
                _state.update { reduce(it, PodsEvent.Control(false, System.currentTimeMillis())) }
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(30_000L)
        }
    }

    /** Scans until cancelled. Called by [PodsService] for as long as it runs. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun run(): Unit = coroutineScope {
        var lockedModel: Int? = null
        var selector = NearestPodsSelector()
        launch {
            prefs.lockedModelCode.collect {
                lockedModel = it
                selector = NearestPodsSelector()
            }
        }
        launch {
            combine(prefs.assistantLeft, prefs.assistantRight, ::Pair).distinctUntilChanged().collect { stems ->
                val changed = assistantStems != null
                assistantStems = stems
                // On a change, also turn raw gestures off again when no stem uses the assistant.
                if (changed) send(rawGesturesPacket(stems))
            }
        }
        launch {
            connector.connectedDevice.collectLatest { device -> if (device != null) runControl(device) }
        }
        launch {
            while (true) {
                delay(5_000)
                _state.update { reduce(it, PodsEvent.Tick(System.currentTimeMillis())) }
            }
        }
        wantsFastScan
            // Android silently blocks an app that starts more than 5 scans in 30 s, so leaving
            // fast mode is delayed: brief flips (popup closing, app switching) cause no restart.
            .transformLatest { fast ->
                if (!fast) delay(FAST_SCAN_LINGER_MILLIS)
                emit(fast)
            }
            .distinctUntilChanged()
            .flatMapLatest { fast ->
                Log.i(LOG_TAG, "Scan starting, fast=$fast")
                scanner.adverts(lowLatency = fast)
            }
            .retryWhen { cause, _ ->
                Log.w(LOG_TAG, "Scan stopped: ${cause.message}; retrying")
                _scanError.value = cause.message
                delay(5_000)
                true
            }
            .collect { advert ->
                _scanError.value = null
                val now = System.currentTimeMillis()
                val accepted = selector.accept(advert.address, advert.rssi, advert.snapshot.modelCode, lockedModel, now)
                if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                    val s = advert.snapshot
                    Log.d(
                        LOG_TAG,
                        "adv ${advert.address.takeLast(5)} ${advert.rssi}dBm ${if (accepted) "ok" else "skip"} " +
                            "L=${s.left.percent} R=${s.right.percent} C=${s.case.percent} lid=${s.lid} " +
                            "ear=${s.leftInEar}/${s.rightInEar}",
                    )
                }
                if (accepted) _state.update { reduce(it, PodsEvent.Ble(advert.snapshot, advert.rssi, now)) }
            }
    }
}

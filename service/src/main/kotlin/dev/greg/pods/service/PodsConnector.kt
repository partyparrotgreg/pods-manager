package dev.greg.pods.service

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.greg.pods.proto.model.AudioLink
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks and requests the phone's media audio connection (A2DP) to the paired AirPods.
 *
 * Android has no public API to connect an audio profile. `BluetoothA2dp.connect(BluetoothDevice)`
 * is a non-SDK method, so it is called by reflection and may stop working on a future OS build.
 * Verified on a Pixel 8a, Android 17 (2026-12-06). The hands-free equivalent needs
 * MODIFY_PHONE_STATE, which only system apps get; the stack connects hands-free itself once
 * A2DP is up.
 */
@Singleton
@SuppressLint("MissingPermission")
class PodsConnector @Inject constructor(@ApplicationContext private val context: Context) {

    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var a2dp: BluetoothProfile? = null
    private var started = false
    private val memory = context.getSharedPreferences("pods_connector", Context.MODE_PRIVATE)

    private val _link = MutableStateFlow(AudioLink.UNKNOWN)
    val link: StateFlow<AudioLink> = _link.asStateFlow()

    /** The benchmark: milliseconds from the last [connect] request to audio connected. */
    private val _lastConnectMillis = MutableStateFlow<Long?>(null)
    val lastConnectMillis: StateFlow<Long?> = _lastConnectMillis.asStateFlow()
    private var connectRequestedAt = 0L

    /** The pair whose audio is connected to this phone, or null. The control channel follows it. */
    private val _connectedDevice = MutableStateFlow<BluetoothDevice?>(null)
    val connectedDevice: StateFlow<BluetoothDevice?> = _connectedDevice.asStateFlow()

    private val hasPermission: Boolean
        get() = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Safe to call repeatedly; does nothing until BLUETOOTH_CONNECT is granted. */
    fun start() {
        if (started || adapter == null || !hasPermission) return
        started = true
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                a2dp = proxy
                refresh()
            }

            override fun onServiceDisconnected(profile: Int) {
                a2dp = null
            }
        }
        adapter.getProfileProxy(context, listener, BluetoothProfile.A2DP)
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = refresh()
            },
            IntentFilter().apply {
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            },
        )
    }

    /** Asks the phone to connect audio to the pods. Returns false when the request could not be made. */
    fun connect(): Boolean {
        start()
        val proxy = a2dp ?: return false.also { Log.w(LOG_TAG, "Connect: A2DP service not ready") }
        // The controller pages one device at a time and gives an absent one about 10 s, so a
        // stale pairing tried first delays the real pods by that long (measured: 16.7 s total).
        // Once a pair has connected, only that address is tried.
        val known = memory.getString(KEY_ADDRESS, null)
        val devices = pods().let { all -> all.filter { it.address == known }.ifEmpty { all } }
        connectRequestedAt = SystemClock.elapsedRealtime()
        if (devices.isEmpty()) Log.w(LOG_TAG, "Connect: no paired AirPods found")
        return devices.map { device ->
            try {
                proxy.javaClass.getMethod("connect", BluetoothDevice::class.java).invoke(proxy, device) as Boolean
            } catch (e: ReflectiveOperationException) {
                Log.w(LOG_TAG, "Connect to ${device.name} failed: ${e.cause ?: e}")
                false
            }.also { Log.i(LOG_TAG, "Connect requested for ${device.name}: $it") }
        }.any { it }
    }

    private fun refresh() {
        val proxy = a2dp
        val devices = pods()
        val states = devices.map { proxy?.getConnectionState(it) }
        val connected = devices.getOrNull(states.indexOf(BluetoothProfile.STATE_CONNECTED))
        _connectedDevice.value = connected
        if (connected != null) memory.edit().putString(KEY_ADDRESS, connected.address).apply()
        if (connectRequestedAt != 0L && BluetoothProfile.STATE_CONNECTED in states) {
            val took = SystemClock.elapsedRealtime() - connectRequestedAt
            connectRequestedAt = 0L
            _lastConnectMillis.value = took
            Log.i(LOG_TAG, "Connect took $took ms")
        }
        _link.value = when {
            proxy == null || states.isEmpty() -> AudioLink.UNKNOWN
            BluetoothProfile.STATE_CONNECTED in states -> AudioLink.CONNECTED
            BluetoothProfile.STATE_CONNECTING in states -> AudioLink.CONNECTING
            else -> AudioLink.DISCONNECTED
        }
    }

    private companion object {
        /** Address of the pair that last connected. */
        const val KEY_ADDRESS = "address"
    }

    /**
     * Paired devices that look like AirPods. Matched by name because Android does not expose
     * Apple's model ID for a bond; a phone can hold several (an older pair, a renamed one).
     */
    private fun pods(): List<BluetoothDevice> =
        if (!hasPermission) emptyList()
        else adapter?.bondedDevices.orEmpty().filter { it.name?.contains("AirPods", ignoreCase = true) == true }
}

package dev.greg.pods.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.greg.pods.proto.ble.BleSnapshot
import dev.greg.pods.proto.ble.ProximityPairingParser
import javax.inject.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class BleAdvert(val address: String, val rssi: Int, val snapshot: BleSnapshot)

class BleScannerException(message: String) : Exception(message)

class BleScanner @Inject constructor(@ApplicationContext private val context: Context) {

    /**
     * Proximity pairing adverts from any nearby AirPods. Fails with [BleScannerException] when
     * Bluetooth is off or the scan cannot start. Caller must hold BLUETOOTH_SCAN.
     */
    @SuppressLint("MissingPermission")
    fun adverts(lowLatency: Boolean): Flow<BleAdvert> = callbackFlow {
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
            ?: throw BleScannerException("Bluetooth is off or unavailable")

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val data = result.scanRecord
                    ?.getManufacturerSpecificData(ProximityPairingParser.APPLE_COMPANY_ID) ?: return
                val snapshot = ProximityPairingParser.parse(data) ?: return
                trySend(BleAdvert(result.device.address, result.rssi, snapshot))
            }

            override fun onScanFailed(errorCode: Int) {
                close(BleScannerException("BLE scan failed with code $errorCode"))
            }
        }

        val filter = ScanFilter.Builder()
            .setManufacturerData(
                ProximityPairingParser.APPLE_COMPANY_ID,
                byteArrayOf(ProximityPairingParser.MESSAGE_TYPE.toByte(), ProximityPairingParser.MESSAGE_LENGTH.toByte()),
                byteArrayOf(0xFF.toByte(), 0xFF.toByte()),
            )
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(if (lowLatency) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_LOW_POWER)
            .build()

        try {
            scanner.startScan(listOf(filter), settings, callback)
        } catch (e: SecurityException) {
            throw BleScannerException("Missing BLUETOOTH_SCAN permission")
        }
        awaitClose {
            // Throws if Bluetooth was switched off meanwhile; nothing is left to stop then.
            runCatching { scanner.stopScan(callback) }
        }
    }
}

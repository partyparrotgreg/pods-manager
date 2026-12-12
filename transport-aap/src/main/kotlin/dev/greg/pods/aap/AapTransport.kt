package dev.greg.pods.aap

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.ParcelUuid
import android.util.Log
import dev.greg.pods.proto.aap.Aap
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass

private const val TAG = "PODS"

/**
 * The AAP control channel: a Classic Bluetooth L2CAP socket to the pods.
 *
 * Android's public API only opens L2CAP channels over LE. A Classic one needs BluetoothSocket's
 * hidden constructor, whose signature has changed between releases, so the constructor is found
 * by its parameter types at runtime.
 */
class AapTransport @Inject constructor() {

    /**
     * Connects, then emits every packet the pods send. Packets from [outgoing] are written by a
     * single writer, in order. The flow ends with an IOException when the link drops.
     */
    @SuppressLint("MissingPermission")
    fun session(device: BluetoothDevice, outgoing: ReceiveChannel<ByteArray>): Flow<ByteArray> = channelFlow {
        val socket = openSocket(device)
        try {
            socket.connect()
        } catch (e: IOException) {
            socket.close()
            throw e
        }
        Log.i(TAG, "AAP connected")
        launch {
            for (packet in outgoing) {
                socket.outputStream.write(packet)
                socket.outputStream.flush()
            }
        }
        launch {
            // L2CAP keeps packet boundaries: one read returns one packet.
            val buffer = ByteArray(2048)
            try {
                while (true) {
                    val n = socket.inputStream.read(buffer)
                    if (n < 0) break
                    send(buffer.copyOf(n))
                }
                close(IOException("AAP socket closed by the pods"))
            } catch (e: IOException) {
                close(e)
            }
        }
        // Closing the socket is what unblocks the reader.
        awaitClose { runCatching { socket.close() } }
    }.flowOn(Dispatchers.IO)

    private fun openSocket(device: BluetoothDevice): BluetoothSocket {
        HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/BluetoothSocket;")
        val constructors = BluetoothSocket::class.java.declaredConstructors
        val failures = mutableListOf<String>()
        val known = setOf(
            BluetoothDevice::class.java, BluetoothAdapter::class.java, ParcelUuid::class.java,
            Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
        )
        for (constructor in constructors.sortedBy { it.parameterCount }) {
            val types = constructor.parameterTypes
            if (BluetoothDevice::class.java !in types || ParcelUuid::class.java !in types) continue
            if (types.any { it !in known }) continue
            val ints = types.count { it == Int::class.javaPrimitiveType }
            var intIndex = 0
            var boolIndex = 0
            val args = types.map { type ->
                when (type) {
                    BluetoothDevice::class.java -> device
                    BluetoothAdapter::class.java -> BluetoothAdapter.getDefaultAdapter()
                    ParcelUuid::class.java -> SERVICE_UUID
                    // First int is the socket type, last the PSM; any in between is a file descriptor.
                    Int::class.javaPrimitiveType -> when (intIndex++) {
                        0 -> TYPE_L2CAP
                        ints - 1 -> Aap.PSM
                        else -> -1
                    }
                    // The first two booleans are authenticate and encrypt.
                    Boolean::class.javaPrimitiveType -> boolIndex++ < 2
                    else -> null
                }
            }
            try {
                constructor.isAccessible = true
                return constructor.newInstance(*args.toTypedArray()) as BluetoothSocket
            } catch (e: Exception) {
                // Reflection reports a wrong guess as several unrelated exception types.
                failures += "${types.joinToString { it.simpleName }}: ${e.cause ?: e}"
            }
        }
        throw IOException(
            "No usable BluetoothSocket constructor. Found ${constructors.size}: " +
                constructors.joinToString(" | ") { c -> c.parameterTypes.joinToString { it.simpleName } } +
                ". Failures: $failures",
        )
    }

    private companion object {
        /** BluetoothSocket.TYPE_L2CAP, a hidden constant. */
        const val TYPE_L2CAP = 3

        /** The AAP service UUID the pods list over SDP (LibrePods, services/AirPodsService.kt). */
        val SERVICE_UUID: ParcelUuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
    }
}

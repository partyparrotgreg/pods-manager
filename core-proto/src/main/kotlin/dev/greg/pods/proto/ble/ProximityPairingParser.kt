package dev.greg.pods.proto.ble

import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.LidState

/** One decoded proximity pairing advertisement. Only the unencrypted fields. */
data class BleSnapshot(
    val modelCode: Int,
    val left: Battery,
    val right: Battery,
    val case: Battery,
    val leftInEar: Boolean,
    val rightInEar: Boolean,
    val lid: LidState,
    val primaryIsLeft: Boolean,
    val colorCode: Int,
)

/**
 * Parser for Apple Continuity "proximity pairing" (type 0x07) inside manufacturer data for
 * company ID 0x004C.
 *
 * Layout facts come from CAPod (GPLv3, used as documentation only, no code copied):
 * pods/core/apple/ble/protocol/ProximityPairing.kt and devices/{ApplePods,DualApplePods}.kt.
 * Offsets below count from the first byte after type + length.
 *
 *   [0]      prefix, must be 0x01
 *   [1..2]   model ID, big-endian
 *   [3]      status: bit5 primary pod is left, bit6 this pod in case, bit2 both in case,
 *            bit1/bit3 in-ear (which is left depends on bit5 xor bit6)
 *   [4]      pod battery nibbles, deciles; 0xF = unknown
 *   [5]      high nibble: charging flags (bit0/bit1 pods, bit2 case); low nibble: case battery
 *   [6]      lid: bit3 clear = open. Only meaningful from a pod that is in the case
 *   [7]      colour
 *   [8]      unused
 *   [9..24]  AES-encrypted block (exact battery); not decoded here
 */
object ProximityPairingParser {
    const val APPLE_COMPANY_ID = 0x004C
    const val MESSAGE_TYPE = 0x07
    const val MESSAGE_LENGTH = 0x19
    private const val PREFIX = 0x01

    /** @param manufacturerData the bytes after the company ID, as Android's ScanRecord returns them. */
    fun parse(manufacturerData: ByteArray): BleSnapshot? {
        val start = findMessage(manufacturerData) ?: return null
        fun u(i: Int) = manufacturerData[start + i].toInt() and 0xFF
        if (u(0) != PREFIX) return null

        val status = u(3)
        val primaryIsLeft = status.bit(5)
        val flipped = !primaryIsLeft
        val thisPodInCase = status.bit(6)
        val bothInCase = status.bit(2)

        val batteryHigh = u(4) shr 4
        val batteryLow = u(4) and 0x0F
        val flags = u(5) shr 4
        val swapEars = flipped xor thisPodInCase

        return BleSnapshot(
            modelCode = (u(1) shl 8) or u(2),
            left = Battery(
                percent = decile(if (flipped) batteryHigh else batteryLow),
                charging = flags.bit(if (flipped) 1 else 0),
            ),
            right = Battery(
                percent = decile(if (flipped) batteryLow else batteryHigh),
                charging = flags.bit(if (flipped) 0 else 1),
            ),
            case = Battery(percent = decile(u(5) and 0x0F), charging = flags.bit(2)),
            leftInEar = status.bit(if (swapEars) 3 else 1),
            rightInEar = status.bit(if (swapEars) 1 else 3),
            lid = when {
                !thisPodInCase && !bothInCase -> LidState.UNKNOWN
                u(6).bit(3) -> LidState.CLOSED
                else -> LidState.OPEN
            },
            primaryIsLeft = primaryIsLeft,
            colorCode = u(7),
        )
    }

    /** Continuity data is a chain of type-length-value messages. Returns the offset of the 0x07 value. */
    private fun findMessage(data: ByteArray): Int? {
        var i = 0
        while (i + 2 <= data.size) {
            val type = data[i].toInt() and 0xFF
            val length = data[i + 1].toInt() and 0xFF
            val value = i + 2
            if (value + length > data.size) return null
            if (type == MESSAGE_TYPE) return value.takeIf { length == MESSAGE_LENGTH }
            i = value + length
        }
        return null
    }

    private fun decile(nibble: Int): Int? = when {
        nibble == 0xF -> null
        nibble > 10 -> 100
        else -> nibble * 10
    }

    private fun Int.bit(n: Int) = (this shr n) and 1 == 1
}

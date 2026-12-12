package dev.greg.pods.proto.aap

import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.ListeningMode

/** A decoded packet from the pods. */
sealed interface AapMessage {
    /** A null battery means that part did not appear in the report or is disconnected. */
    data class BatteryReport(val left: Battery?, val right: Battery?, val case: Battery?) : AapMessage
    data class EarDetection(val primary: EarState, val secondary: EarState) : AapMessage
    /** The pods report a setting, on change and once after notifications are requested. */
    data class Setting(val id: Int, val value: Int, val value2: Int = 0) : AapMessage
    /**
     * One head-tracking sample from AirPods Pro 3: three raw orientation values. Per LibrePods
     * (utils/HeadOrientation.kt) pitch is (o2 + o3) / 2 and yaw is (o2 - o3) / 2, where 32000
     * units are 180 degrees; both recordings in test/resources/aap agree with that.
     */
    data class HeadMotion(val o1: Int, val o2: Int, val o3: Int) : AapMessage {
        val pitch: Int get() = (o2 + o3) / 2
        val yaw: Int get() = (o2 - o3) / 2
    }

    /** A stem press handed to the host; see [Aap.SETTING_RAW_GESTURES]. */
    data class StemPress(val type: StemPressType, val leftPod: Boolean) : AapMessage
    data class Other(val opcode: Int) : AapMessage
}

enum class EarState { IN_EAR, OUT_OF_EAR, IN_CASE }

/** Wire values from LibrePods' AACPManager.kt (StemPressType). */
enum class StemPressType(val wire: Int) { SINGLE(0x05), DOUBLE(0x06), TRIPLE(0x07), LONG(0x08) }

/**
 * Apple Accessory Protocol packets, sent over a Classic Bluetooth L2CAP channel on [PSM].
 *
 * Every byte value here comes from LibrePods (GPLv3, used as documentation only):
 * docs/AAP Definitions.md, docs/control_commands.md and bluetooth/AACPManager.kt. Their
 * reference device is AirPods Pro 2 (USB-C); values are confirmed on Pro 3 only where noted.
 */
object Aap {
    const val PSM = 0x1001

    /** Every packet except the handshake starts with this, then a 2-byte little-endian opcode. */
    private val HEADER = bytes(0x04, 0x00, 0x04, 0x00)

    private const val OP_BATTERY = 0x04
    private const val OP_EAR_DETECTION = 0x06
    private const val OP_CONTROL = 0x09
    private const val OP_REQUEST_NOTIFICATIONS = 0x0F
    private const val OP_HEAD_TRACKING = 0x17
    private const val OP_STEM_PRESS = 0x19
    private const val OP_SET_FEATURE_FLAGS = 0x4D

    /** Control command identifiers (docs/control_commands.md). On/off settings use 0x01 on, 0x02 off. */
    const val SETTING_LISTENING_MODE = 0x0D
    const val SETTING_CONVERSATIONAL_AWARENESS = 0x28
    const val SETTING_EAR_DETECTION = 0x0A
    const val SETTING_ONE_POD_ANC = 0x1B

    /**
     * "Raw Gestures config" (docs/control_commands.md, 0x39): a bitmask of stem presses the pods
     * hand to the host as [AapMessage.StemPress] instead of acting on themselves. Long press = 0x08.
     * (The documented "ClickHoldMode" 0x16 = Siri was tried on AirPods Pro 3 and had no effect.)
     */
    const val SETTING_RAW_GESTURES = 0x39
    const val RAW_GESTURE_LONG_PRESS = 0x08
    const val SETTING_VOLUME_SWIPE = 0x25
    const val SETTING_ADAPTIVE_STRENGTH = 0x2E

    /**
     * "Allow Off Option for Listening Mode" (docs/control_commands.md, 0x34). While it is off the
     * pods refuse the Off mode with an error tone (seen on AirPods Pro 3, 2026-12-06).
     */
    const val SETTING_ALLOW_OFF_MODE = 0x34
    const val ON = 0x01
    const val OFF = 0x02

    /** Must be sent first; the pods ignore everything else until they get it. Sent without header. */
    val HANDSHAKE = bytes(0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00, 0, 0, 0, 0, 0, 0, 0, 0)

    /**
     * Enables Adaptive mode and Conversational Awareness during playback. 0xD7 is what
     * AACPManager.kt sends; the doc's macOS capture has 0xFF in that position.
     */
    val SET_FEATURE_FLAGS = packet(OP_SET_FEATURE_FLAGS, 0xD7, 0, 0, 0, 0, 0, 0, 0)

    /** Asks the pods to push battery, ear and setting changes. */
    val REQUEST_NOTIFICATIONS = packet(OP_REQUEST_NOTIFICATIONS, 0xFF, 0xFF, 0xFF, 0xFF)

    /**
     * Start and stop the head-tracking stream (docs/AAP Definitions.md, "Head Tracking").
     * On AirPods Pro 3 (2026-12-06) this pair only produces 45-byte packets with a counter and
     * no motion values; the ALT pair below produces 80-byte motion samples at 25 per second.
     * Samples decode to [AapMessage.HeadMotion].
     */
    val START_HEAD_TRACKING = packet(
        OP_HEAD_TRACKING, 0x00, 0x00, 0x10, 0x00, 0x10, 0x00, 0x08, 0xA1, 0x02, 0x42, 0x0B, 0x08, 0x0E, 0x10,
        0x02, 0x1A, 0x05, 0x01, 0x40, 0x9C, 0x00, 0x00,
    )
    val STOP_HEAD_TRACKING = packet(
        OP_HEAD_TRACKING, 0x00, 0x00, 0x10, 0x00, 0x11, 0x00, 0x08, 0x7E, 0x10, 0x02, 0x42, 0x0B, 0x08, 0x4E,
        0x10, 0x02, 0x1A, 0x05, 0x01, 0x00, 0x00, 0x00, 0x00,
    )

    /** The alternative start/stop pair in LibrePods' AACPManager.kt. The one that works on Pro 3. */
    val START_HEAD_TRACKING_ALT = packet(
        OP_HEAD_TRACKING, 0x00, 0x00, 0x10, 0x00, 0x0F, 0x00, 0x08, 0x73, 0x42, 0x0B, 0x08, 0x10, 0x10, 0x02,
        0x1A, 0x05, 0x01, 0x40, 0x9C, 0x00, 0x00,
    )
    val STOP_HEAD_TRACKING_ALT = packet(
        OP_HEAD_TRACKING, 0x00, 0x00, 0x10, 0x00, 0x0F, 0x00, 0x08, 0x75, 0x42, 0x0B, 0x08, 0x10, 0x10, 0x02,
        0x1A, 0x05, 0x01, 0x00, 0x00, 0x00, 0x00,
    )

    fun setSetting(id: Int, value: Int): ByteArray = packet(OP_CONTROL, id, value, 0, 0, 0)

    fun setListeningMode(mode: ListeningMode): ByteArray = setSetting(SETTING_LISTENING_MODE, mode.wire)

    /** The packets to send, in order, to switch to [mode]. Off first has to be allowed. */
    fun listeningModeSequence(mode: ListeningMode): List<ByteArray> =
        if (mode == ListeningMode.OFF) listOf(setSetting(SETTING_ALLOW_OFF_MODE, ON), setListeningMode(mode))
        else listOf(setListeningMode(mode))

    fun parse(packet: ByteArray): AapMessage? {
        if (packet.size < 6 || !packet.copyOf(4).contentEquals(HEADER)) return null
        fun u(i: Int) = packet[i].toInt() and 0xFF
        return when (val opcode = u(4)) {
            OP_BATTERY -> parseBattery(packet)
            OP_EAR_DETECTION ->
                if (packet.size < 8) null
                else AapMessage.EarDetection(earState(u(6)) ?: return null, earState(u(7)) ?: return null)
            OP_CONTROL -> if (packet.size < 8) null else AapMessage.Setting(id = u(6), value = u(7), value2 = if (packet.size > 8) u(8) else 0)
            OP_HEAD_TRACKING -> {
                // Measured on AirPods Pro 3: samples are 80 bytes, growing by a byte or two as a
                // counter near the front gets longer, so fields are read from the end. Other
                // packets on this opcode (handshake data) are much shorter or much longer.
                fun s16(fromEnd: Int): Int {
                    val i = packet.size - fromEnd
                    return (u(i) or (u(i + 1) shl 8)).toShort().toInt()
                }
                if (packet.size !in 79..83) AapMessage.Other(opcode)
                else AapMessage.HeadMotion(s16(38), s16(36), s16(34))
            }
            OP_STEM_PRESS -> {
                // `[type] [pod]`, pod 01 = left, 02 = right (AACPManager.kt, StemPressBudType).
                val type = if (packet.size < 8) null else StemPressType.entries.firstOrNull { it.wire == u(6) }
                if (type == null || u(7) !in 1..2) AapMessage.Other(opcode) else AapMessage.StemPress(type, leftPod = u(7) == 1)
            }
            else -> AapMessage.Other(opcode)
        }
    }

    /** `[count] ([component] 01 [level] [status] 01) x count`; components 08 case, 04 left, 02 right. */
    private fun parseBattery(packet: ByteArray): AapMessage.BatteryReport? {
        fun u(i: Int) = packet[i].toInt() and 0xFF
        if (packet.size < 7) return null
        val count = u(6)
        if (packet.size < 7 + count * 5) return null
        val parts = (0 until count).associate { i ->
            val at = 7 + i * 5
            val level = u(at + 2)
            // Documented status: 01 charging, 02 discharging, 04 disconnected. Real AirPods Pro 3
            // also send 05 with a valid level for a pod charging in the case, so the status is
            // read as bits: bit 0 = charging; a bare 04 or 00 carries no usable level.
            val status = u(at + 3)
            val battery = if (status == 0x04 || status == 0x00 || level > 100) null
            else Battery(level, charging = status and 0x01 != 0)
            u(at) to battery
        }
        return AapMessage.BatteryReport(left = parts[0x04], right = parts[0x02], case = parts[0x08])
    }

    private fun earState(value: Int): EarState? = when (value) {
        0x00 -> EarState.IN_EAR
        0x01 -> EarState.OUT_OF_EAR
        0x02 -> EarState.IN_CASE
        else -> null
    }

    private fun packet(opcode: Int, vararg data: Int): ByteArray = HEADER + bytes(opcode, 0x00) + bytes(*data)

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}

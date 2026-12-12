package dev.greg.pods.proto.aap

import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.ListeningMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AapTest {
    private fun hex(s: String): ByteArray =
        s.filterNot { it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `battery report - example from LibrePods AAP Definitions`() {
        val message = Aap.parse(hex("04 00 04 00 04 00 03 02 01 64 02 01 04 01 63 01 01 08 01 11 02 01"))
        assertEquals(
            AapMessage.BatteryReport(
                left = Battery(99, charging = true),
                right = Battery(100, charging = false),
                case = Battery(17, charging = false),
            ),
            message,
        )
    }

    @Test
    fun `battery report - disconnected part is null`() {
        val message = Aap.parse(hex("04 00 04 00 04 00 02 04 01 50 02 01 08 01 00 04 01")) as AapMessage.BatteryReport
        assertEquals(Battery(80, charging = false), message.left)
        assertNull(message.right)
        assertNull(message.case)
    }

    @Test
    fun `battery report - captured from AirPods Pro 3, left pod charging in the case`() {
        // Real capture, 2026-12-06, one pod in ear and one in the case. Reading status 05 as
        // "charging" is an inference from that situation, not a documented value.
        val message = Aap.parse(hex("04 00 04 00 04 00 03 02 01 50 02 01 04 01 50 05 01 08 01 49 02 01"))
        assertEquals(
            AapMessage.BatteryReport(
                left = Battery(80, charging = true),
                right = Battery(80, charging = false),
                case = Battery(73, charging = false),
            ),
            message,
        )
    }

    @Test
    fun `ear detection and settings`() {
        assertEquals(
            AapMessage.EarDetection(EarState.IN_EAR, EarState.IN_CASE),
            Aap.parse(hex("04 00 04 00 06 00 00 02")),
        )
        assertEquals(
            AapMessage.Setting(Aap.SETTING_LISTENING_MODE, ListeningMode.TRANSPARENCY.wire),
            Aap.parse(hex("04 00 04 00 09 00 0d 03 00 00 00")),
        )
    }

    @Test
    fun `outgoing packets match the documented bytes`() {
        assertArrayEquals(hex("04 00 04 00 09 00 0d 02 00 00 00"), Aap.setListeningMode(ListeningMode.NOISE_CANCELLATION))
        assertArrayEquals(hex("04 00 04 00 09 00 28 01 00 00 00"), Aap.setSetting(Aap.SETTING_CONVERSATIONAL_AWARENESS, Aap.ON))
        assertArrayEquals(hex("04 00 04 00 0f 00 ff ff ff ff"), Aap.REQUEST_NOTIFICATIONS)
        assertArrayEquals(hex("04 00 04 00 4d 00 d7 00 00 00 00 00 00 00"), Aap.SET_FEATURE_FLAGS)
    }

    @Test
    fun `switching to Off first allows the Off mode`() {
        val packets = Aap.listeningModeSequence(ListeningMode.OFF)
        assertEquals(2, packets.size)
        assertArrayEquals(hex("04 00 04 00 09 00 34 01 00 00 00"), packets[0])
        assertArrayEquals(hex("04 00 04 00 09 00 0d 01 00 00 00"), packets[1])
        assertEquals(1, Aap.listeningModeSequence(ListeningMode.ADAPTIVE).size)
    }

    @Test
    fun `head tracking start and stop packets`() {
        assertArrayEquals(
            hex("04 00 04 00 17 00 00 00 10 00 10 00 08 A1 02 42 0B 08 0E 10 02 1A 05 01 40 9C 00 00"),
            Aap.START_HEAD_TRACKING,
        )
        assertArrayEquals(
            hex("04 00 04 00 17 00 00 00 10 00 11 00 08 7E 10 02 42 0B 08 4E 10 02 1A 05 01 00 00 00 00"),
            Aap.STOP_HEAD_TRACKING,
        )
    }

    @Test
    fun `stem press notifications`() {
        assertEquals(AapMessage.StemPress(StemPressType.LONG, leftPod = true), Aap.parse(hex("04 00 04 00 19 00 08 01")))
        assertEquals(AapMessage.StemPress(StemPressType.SINGLE, leftPod = false), Aap.parse(hex("04 00 04 00 19 00 05 02")))
        assertEquals(AapMessage.Other(0x19), Aap.parse(hex("04 00 04 00 19 00 09 01")))
        assertArrayEquals(
            hex("04 00 04 00 09 00 39 08 00 00 00"),
            Aap.setSetting(Aap.SETTING_RAW_GESTURES, Aap.RAW_GESTURE_LONG_PRESS),
        )
    }

    @Test
    fun `rejects truncated and foreign packets`() {
        assertNull(Aap.parse(hex("04 00 04 00 04 00 03 02 01 64")))
        assertNull(Aap.parse(hex("01 02 03 04 05 06")))
        assertNull(Aap.parse(hex("04 00 04 00 06 00 07 00")))
        assertEquals(AapMessage.Other(0x1d), Aap.parse(hex("04 00 04 00 1d 00 00")))
    }
}

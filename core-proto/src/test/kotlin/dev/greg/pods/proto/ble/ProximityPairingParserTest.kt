package dev.greg.pods.proto.ble

import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.LidState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * These frames are SYNTHETIC: built by hand from the documented layout, not captured from real
 * AirPods. They pin the parser to the documented layout. Replace or extend them with real hex
 * from an HCI snoop log (see docs/PLAN.md, Debugging and testing).
 */
class ProximityPairingParserTest {

    /** 07 19 01 <model> <status> <battery> <flags|case> <lid> <colour> 00 + 16 encrypted bytes. */
    private fun frame(status: Int, battery: Int, flagsCase: Int, lid: Int, model: Int = 0x2720): ByteArray =
        hex("0719 01 %04X %02X %02X %02X %02X 00 00".format(model, status, battery, flagsCase, lid)) + ByteArray(16)

    private fun hex(s: String): ByteArray =
        s.filterNot { it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `both pods in open case, left primary`() {
        // status 0x64: left primary (bit5), this pod in case (bit6), both in case (bit2)
        // battery 0x98: right 90, left 80. flags 0x5 = left + case charging, case battery 7
        val s = ProximityPairingParser.parse(frame(status = 0x64, battery = 0x98, flagsCase = 0x57, lid = 0x31))!!
        assertEquals(0x2720, s.modelCode)
        assertEquals(Battery(80, charging = true), s.left)
        assertEquals(Battery(90, charging = false), s.right)
        assertEquals(Battery(70, charging = true), s.case)
        assertEquals(LidState.OPEN, s.lid)
        assertTrue(s.primaryIsLeft)
        assertFalse(s.leftInEar)
        assertFalse(s.rightInEar)
    }

    @Test
    fun `right primary flips battery nibbles and charging bits`() {
        // status 0x44: right primary, this pod in case, both in case
        val s = ProximityPairingParser.parse(frame(status = 0x44, battery = 0x98, flagsCase = 0x1A, lid = 0x39))!!
        assertEquals(Battery(90, charging = false), s.left)
        assertEquals(Battery(80, charging = true), s.right)
        assertEquals(Battery(100, charging = false), s.case)
        assertEquals(LidState.CLOSED, s.lid)
        assertFalse(s.primaryIsLeft)
    }

    @Test
    fun `in-ear bits follow the primary pod`() {
        val leftPrimary = ProximityPairingParser.parse(frame(status = 0x22, battery = 0xAA, flagsCase = 0x0F, lid = 0))!!
        assertTrue(leftPrimary.leftInEar)
        assertFalse(leftPrimary.rightInEar)

        val rightPrimary = ProximityPairingParser.parse(frame(status = 0x02, battery = 0xAA, flagsCase = 0x0F, lid = 0))!!
        assertFalse(rightPrimary.leftInEar)
        assertTrue(rightPrimary.rightInEar)

        val bothWorn = ProximityPairingParser.parse(frame(status = 0x2A, battery = 0xAA, flagsCase = 0x0F, lid = 0))!!
        assertTrue(bothWorn.leftInEar && bothWorn.rightInEar)
    }

    @Test
    fun `unknown nibbles and lid from a pod outside the case`() {
        val s = ProximityPairingParser.parse(frame(status = 0x2A, battery = 0xF5, flagsCase = 0x0F, lid = 0x31))!!
        assertEquals(Battery(50, charging = false), s.left)
        assertNull(s.right.percent)
        assertNull(s.case.percent)
        assertEquals(LidState.UNKNOWN, s.lid)
    }

    @Test
    fun `finds the message after another continuity message`() {
        val nearbyInfo = hex("10 05 01 18 00 00 00")
        val s = ProximityPairingParser.parse(nearbyInfo + frame(status = 0x64, battery = 0x55, flagsCase = 0x05, lid = 0))
        assertEquals(50, s?.left?.percent)
    }

    @Test
    fun `rejects frames that are not proximity pairing`() {
        val good = frame(status = 0x64, battery = 0x55, flagsCase = 0x05, lid = 0)
        assertNull(ProximityPairingParser.parse(ByteArray(0)))
        assertNull(ProximityPairingParser.parse(hex("10 05 01 18 00 00 00")))
        assertNull(ProximityPairingParser.parse(good.copyOf(20)))
        assertNull(ProximityPairingParser.parse(good.also { it[2] = 0x02 }))
        assertNull(ProximityPairingParser.parse(hex("07 0F") + ByteArray(15)))
    }
}

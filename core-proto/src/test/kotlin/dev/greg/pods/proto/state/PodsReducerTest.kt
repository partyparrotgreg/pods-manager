package dev.greg.pods.proto.state

import dev.greg.pods.proto.aap.AapMessage
import dev.greg.pods.proto.aap.EarState
import dev.greg.pods.proto.ble.BleSnapshot
import dev.greg.pods.proto.ble.NearestPodsSelector
import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.LidState
import dev.greg.pods.proto.model.PodsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodsReducerTest {

    private fun snap(
        left: Int? = 80,
        right: Int? = 90,
        case: Int? = 70,
        lid: LidState = LidState.OPEN,
        model: Int = 0x2720,
    ) = BleSnapshot(
        modelCode = model,
        left = Battery(left, false),
        right = Battery(right, false),
        case = Battery(case, true),
        leftInEar = false,
        rightInEar = false,
        lid = lid,
        primaryIsLeft = true,
        colorCode = 0,
    )

    private fun PodsState.ble(s: BleSnapshot, at: Long) = reduce(this, PodsEvent.Ble(s, rssi = -40, atMillis = at))

    @Test
    fun `advert marks pods nearby with its values`() {
        val s = PodsState().ble(snap(), at = 1_000)
        assertTrue(s.nearby)
        assertEquals(80, s.left.percent)
        assertEquals(LidState.OPEN, s.lid)
    }

    @Test
    fun `unknown battery keeps the last known level without charging`() {
        val s = PodsState().ble(snap(), at = 1_000).ble(snap(case = null, lid = LidState.UNKNOWN), at = 2_000)
        assertEquals(Battery(70, charging = false), s.case)
    }

    @Test
    fun `unknown lid is held briefly then dropped`() {
        val open = PodsState().ble(snap(), at = 1_000)
        assertEquals(LidState.OPEN, open.ble(snap(lid = LidState.UNKNOWN), at = 3_000).lid)
        assertEquals(LidState.UNKNOWN, open.ble(snap(lid = LidState.UNKNOWN), at = 1_000 + LID_HOLD_MILLIS + 1).lid)
    }

    @Test
    fun `a different model resets last known values`() {
        val s = PodsState().ble(snap(), at = 1_000).ble(snap(left = null, model = 0x1420), at = 2_000)
        assertEquals(null, s.left.percent)
    }

    @Test
    fun `tick times out nearby but keeps batteries`() {
        val seen = PodsState().ble(snap(), at = 1_000)
        assertTrue(reduce(seen, PodsEvent.Tick(1_000 + NEARBY_TIMEOUT_MILLIS)).nearby)
        val gone = reduce(seen, PodsEvent.Tick(1_001 + NEARBY_TIMEOUT_MILLIS))
        assertFalse(gone.nearby)
        assertEquals(LidState.UNKNOWN, gone.lid)
        assertEquals(80, gone.left.percent)
    }

    @Test
    fun `selector ignores weak, far and wrong-model pods`() {
        val sel = NearestPodsSelector()
        assertTrue(sel.accept("mine-L", rssi = -40, modelCode = 0x2720, lockedModelCode = 0x2720, nowMillis = 0))
        assertTrue("other pod of the same pair", sel.accept("mine-R", -46, 0x2720, 0x2720, 100))
        assertFalse("stranger across the room", sel.accept("theirs", -65, 0x2720, 0x2720, 200))
        assertFalse("wrong model", sel.accept("pro2", -30, 0x1420, 0x2720, 300))
        assertFalse("too weak", sel.accept("far", -85, 0x2720, null, 400))
        assertTrue("accepted once mine have gone quiet", sel.accept("theirs", -65, 0x2720, 0x2720, 10_000))
    }

    @Test
    fun `closing the lid on both pods drops the control link and reads as closed`() {
        var s = PodsState().ble(snap(lid = LidState.OPEN), at = 1_000)
        s = reduce(s, PodsEvent.Control(true, 1_100))
        s = reduce(s, PodsEvent.Aap(AapMessage.EarDetection(EarState.IN_CASE, EarState.IN_CASE), 1_200))
        assertEquals(LidState.OPEN, s.lid)
        s = reduce(s, PodsEvent.Control(false, 2_000))
        assertEquals(LidState.CLOSED, s.lid)
    }

    @Test
    fun `losing the control link with a pod still out leaves the lid alone`() {
        var s = PodsState().ble(snap(lid = LidState.OPEN), at = 1_000)
        s = reduce(s, PodsEvent.Control(true, 1_100))
        s = reduce(s, PodsEvent.Aap(AapMessage.EarDetection(EarState.IN_EAR, EarState.IN_CASE), 1_200))
        s = reduce(s, PodsEvent.Control(false, 2_000))
        assertEquals(LidState.OPEN, s.lid)
    }

    @Test
    fun `an open case that goes quiet is treated as closed`() {
        var s = PodsState().ble(snap(lid = LidState.OPEN), at = 1_000)
        s = reduce(s, PodsEvent.Tick(1_000 + LID_OPEN_SILENCE_MILLIS))
        assertEquals(LidState.OPEN, s.lid)
        s = reduce(s, PodsEvent.Tick(1_001 + LID_OPEN_SILENCE_MILLIS))
        assertEquals(LidState.CLOSED, s.lid)
        assertTrue(s.nearby)
    }
}

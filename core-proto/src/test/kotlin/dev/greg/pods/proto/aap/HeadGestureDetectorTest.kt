package dev.greg.pods.proto.aap

import org.junit.Assert.assertEquals
import org.junit.Test

class HeadGestureDetectorTest {

    /** Replays a recording and returns each detected gesture with the cue that was active. */
    private fun replay(name: String): List<Pair<String, HeadGesture>> {
        val detector = HeadGestureDetector()
        var cue = "start"
        val found = mutableListOf<Pair<String, HeadGesture>>()
        javaClass.getResourceAsStream("/aap/$name")!!.bufferedReader().forEachLine { line ->
            when {
                line.startsWith("#") || line.isBlank() -> Unit
                line.startsWith("CUE ") -> cue = line.removePrefix("CUE ")
                else -> {
                    val parts = line.split(" ")
                    val packet = parts.drop(1).map { it.toInt(16).toByte() }.toByteArray()
                    val sample = Aap.parse(packet) as AapMessage.HeadMotion
                    detector.feed(sample, parts[0].toLong())?.let { found += cue to it }
                }
            }
        }
        return found
    }

    @Test
    fun `first recording - one deep nod, then a shake`() {
        assertEquals(listOf("nod" to HeadGesture.NOD, "shake" to HeadGesture.SHAKE), replay("head-gestures-pro3-1.txt"))
    }

    @Test
    fun `second recording - one quick nod, then a short shake`() {
        assertEquals(listOf("nod" to HeadGesture.NOD, "shake" to HeadGesture.SHAKE), replay("head-gestures-pro3-2.txt"))
    }
}

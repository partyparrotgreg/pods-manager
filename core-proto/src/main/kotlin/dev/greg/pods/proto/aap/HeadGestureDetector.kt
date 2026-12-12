package dev.greg.pods.proto.aap

import kotlin.math.abs

enum class HeadGesture { NOD, SHAKE }

/**
 * Finds a nod or a head shake in a stream of [AapMessage.HeadMotion] samples.
 *
 * Our own method, tuned on two recordings from AirPods Pro 3 (test/resources/aap). A gesture is
 * two opposite movements on one axis, each of at least [legUnits], inside [windowMillis]: down
 * then up is a nod, one way then the other is a shake. A shake also tips the head (pitch moves
 * about 0.6 as much as yaw) and a nod barely turns it, so the axis that moved more decides.
 */
class HeadGestureDetector(
    private val legUnits: Int = 1_500, // about 8 degrees
    private val windowMillis: Long = 1_500,
    private val quietMillis: Long = 1_500,
) {
    private val pitch = Axis()
    private val yaw = Axis()
    private var quietUntil = Long.MIN_VALUE

    /** Feed every sample in order. Returns a gesture on the sample that completes it. */
    fun feed(sample: AapMessage.HeadMotion, atMillis: Long): HeadGesture? {
        val nod = pitch.feed(sample.pitch, atMillis)
        val shake = yaw.feed(sample.yaw, atMillis)
        if (atMillis < quietUntil) return null
        val gesture = when {
            shake && yaw.range() > pitch.range() -> HeadGesture.SHAKE
            nod && pitch.range() > yaw.range() -> HeadGesture.NOD
            else -> null
        }
        if (gesture != null) {
            quietUntil = atMillis + quietMillis
            pitch.reset()
            yaw.reset()
        }
        return gesture
    }

    private inner class Axis {
        /** Recent values, for the range moved inside the window. */
        private val recent = ArrayDeque<Pair<Long, Int>>()
        private var extreme = 0
        private var direction = 0 // of the movement in progress: -1, 0 (none yet), +1
        private var legStartedAt = 0L
        private var started = false

        fun reset() {
            started = false
            recent.clear()
        }

        fun range(): Int = if (recent.isEmpty()) 0 else recent.maxOf { it.second } - recent.minOf { it.second }

        /** True on the sample where a second, opposite movement reaches [legUnits]. */
        fun feed(value: Int, at: Long): Boolean {
            recent.addLast(at to value)
            while (recent.first().first < at - windowMillis) recent.removeFirst()
            if (!started) {
                started = true
                extreme = value
                direction = 0
                return false
            }
            val delta = value - extreme
            if (direction == 0) {
                // Waiting for a first movement; the resting point follows slow drift.
                if (abs(delta) >= legUnits) {
                    direction = if (delta > 0) 1 else -1
                    extreme = value
                    legStartedAt = at
                } else if (recent.size > 1 && at - recent.first().first >= windowMillis - 200 && range() < legUnits / 3) {
                    extreme = value
                }
                return false
            }
            if (delta * direction > 0) {
                extreme = value // still moving the same way
                return false
            }
            if (at - legStartedAt > windowMillis) {
                // The first movement was a change of posture, not the start of a gesture.
                direction = 0
                extreme = value
                return false
            }
            if (abs(delta) >= legUnits) {
                direction = 0
                extreme = value
                return true
            }
            return false
        }
    }
}

package dev.greg.pods.proto.state

import dev.greg.pods.proto.aap.Aap
import dev.greg.pods.proto.aap.AapMessage
import dev.greg.pods.proto.aap.EarState
import dev.greg.pods.proto.ble.BleSnapshot
import dev.greg.pods.proto.model.Battery
import dev.greg.pods.proto.model.LidState
import dev.greg.pods.proto.model.ListeningMode
import dev.greg.pods.proto.model.PodsState

sealed interface PodsEvent {
    data class Ble(val snapshot: BleSnapshot, val rssi: Int, val atMillis: Long) : PodsEvent
    data class Tick(val nowMillis: Long) : PodsEvent
    data class Aap(val message: AapMessage, val atMillis: Long) : PodsEvent
    data class Control(val connected: Boolean, val atMillis: Long) : PodsEvent
}

const val NEARBY_TIMEOUT_MILLIS = 30_000L

/** A pod outside the case reports a stale lid byte as UNKNOWN; trust the last real reading this long. */
const val LID_HOLD_MILLIS = 5_000L

/**
 * An open case with pods in it advertises every 1-5 s, and a closed one goes quiet without
 * always announcing the closed lid (measured 2026-12-06). This much silence means it was closed.
 */
const val LID_OPEN_SILENCE_MILLIS = 12_000L

fun reduce(state: PodsState, event: PodsEvent): PodsState = when (event) {
    is PodsEvent.Ble -> onBle(state, event)
    is PodsEvent.Aap -> onAap(state, event)
    is PodsEvent.Control ->
        if (event.connected) state.copy(control = true, nearby = true, lastSeenMillis = event.atMillis)
        else state.copy(
            control = false,
            listeningMode = null,
            settings = emptyMap(),
            bothInCase = false,
            // Both pods were in the case and the link dropped: the lid was closed on them.
            lid = if (state.bothInCase) LidState.CLOSED else state.lid,
            lidSeenMillis = if (state.bothInCase) event.atMillis else state.lidSeenMillis,
        )
    is PodsEvent.Tick -> {
        val silence = event.nowMillis - state.lastSeenMillis
        when {
            state.nearby && !state.control && silence > NEARBY_TIMEOUT_MILLIS ->
                state.copy(nearby = false, lid = LidState.UNKNOWN, leftInEar = false, rightInEar = false, rssi = null)
            state.lid == LidState.OPEN && !state.control && silence > LID_OPEN_SILENCE_MILLIS ->
                state.copy(lid = LidState.CLOSED, lidSeenMillis = event.nowMillis)
            else -> state
        }
    }
}

private fun onBle(state: PodsState, event: PodsEvent.Ble): PodsState {
    val snap = event.snapshot
    // Last known batteries only carry over within the same model.
    val base = if (state.modelCode == snap.modelCode) state else PodsState()
    val lidKnown = snap.lid != LidState.UNKNOWN
    val lidHeld = event.atMillis - base.lidSeenMillis <= LID_HOLD_MILLIS
    return base.copy(
        nearby = true,
        modelCode = snap.modelCode,
        // BLE levels are deciles and seconds old; AAP's exact values win while it is connected.
        left = if (base.control) base.left else merge(base.left, snap.left),
        right = if (base.control) base.right else merge(base.right, snap.right),
        case = if (base.control && base.case.percent != null) base.case else merge(base.case, snap.case),
        leftInEar = if (base.control) base.leftInEar else snap.leftInEar,
        rightInEar = if (base.control) base.rightInEar else snap.rightInEar,
        primaryIsLeft = snap.primaryIsLeft,
        lid = when {
            lidKnown -> snap.lid
            lidHeld -> base.lid
            else -> LidState.UNKNOWN
        },
        rssi = event.rssi,
        lastSeenMillis = event.atMillis,
        lidSeenMillis = if (lidKnown) event.atMillis else base.lidSeenMillis,
    )
}

private fun onAap(state: PodsState, event: PodsEvent.Aap): PodsState {
    val base = state.copy(nearby = true, lastSeenMillis = event.atMillis)
    return when (val m = event.message) {
        is AapMessage.BatteryReport -> base.copy(
            left = m.left ?: base.left.copy(charging = false),
            right = m.right ?: base.right.copy(charging = false),
            case = m.case ?: base.case.copy(charging = false),
        )
        is AapMessage.EarDetection -> {
            val left = if (base.primaryIsLeft) m.primary else m.secondary
            val right = if (base.primaryIsLeft) m.secondary else m.primary
            base.copy(
                leftInEar = left == EarState.IN_EAR,
                rightInEar = right == EarState.IN_EAR,
                bothInCase = m.primary == EarState.IN_CASE && m.secondary == EarState.IN_CASE,
            )
        }
        is AapMessage.Setting ->
            when (m.id) {
                Aap.SETTING_LISTENING_MODE -> base.copy(listeningMode = ListeningMode.fromWire(m.value))
                else -> base.copy(settings = base.settings + (m.id to m.value))
            }
        is AapMessage.HeadMotion, is AapMessage.StemPress, is AapMessage.Other -> base
    }
}

/** An unknown reading means that part is out of range, so keep its last known level. */
private fun merge(old: Battery, new: Battery): Battery =
    if (new.percent != null) new else old.copy(charging = false)

package dev.greg.pods.proto.model

data class Battery(val percent: Int?, val charging: Boolean) {
    companion object {
        val Unknown = Battery(percent = null, charging = false)
    }
}

enum class LidState { OPEN, CLOSED, UNKNOWN }

/** The single state every UI surface renders. Built by [dev.greg.pods.proto.state.reduce]. */
data class PodsState(
    val nearby: Boolean = false,
    val modelCode: Int? = null,
    val left: Battery = Battery.Unknown,
    val right: Battery = Battery.Unknown,
    val case: Battery = Battery.Unknown,
    val leftInEar: Boolean = false,
    val rightInEar: Boolean = false,
    val lid: LidState = LidState.UNKNOWN,
    val rssi: Int? = null,
    val lastSeenMillis: Long = 0,
    val lidSeenMillis: Long = 0,
    /** True while the AAP control channel is up. Its values then win over BLE. */
    val control: Boolean = false,
    val listeningMode: ListeningMode? = null,
    /** Settings the pods have reported, by AAP control identifier. Empty while disconnected. */
    val settings: Map<Int, Int> = emptyMap(),
    /** From BLE; AAP reports ear state as primary/secondary, not left/right. */
    val primaryIsLeft: Boolean = true,
    /** From AAP: both pods are sitting in the case. */
    val bothInCase: Boolean = false,
) {
    val model: PodModel? get() = modelCode?.let(PodModel::fromCode)

    /** An on/off setting (wire 1 = on, 2 = off), or null if the pods have not reported it. */
    fun isOn(settingId: Int): Boolean? = settings[settingId]?.let { it == 1 }
}

package dev.greg.pods.proto.model

/** Wire values from LibrePods docs/AAP Definitions.md, "Noise Control". */
enum class ListeningMode(val wire: Int, val label: String) {
    OFF(0x01, "Off"),
    NOISE_CANCELLATION(0x02, "Noise cancelling"),
    TRANSPARENCY(0x03, "Transparency"),
    ADAPTIVE(0x04, "Adaptive");

    companion object {
        fun fromWire(value: Int): ListeningMode? = entries.firstOrNull { it.wire == value }
    }
}

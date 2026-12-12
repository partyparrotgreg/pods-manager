package dev.greg.pods.proto.model

/**
 * Model IDs as they appear in the proximity pairing advertisement (two bytes, big-endian).
 *
 * Source: CAPod, pods/core/apple/ble/devices/airpods/AirPodsPro*.kt (DEVICE_CODE).
 * AIRPODS_PRO_3 is an inference in CAPod; confirmed here against real Pro 3 on 2026-12-06.
 */
enum class PodModel(val code: Int?, val label: String) {
    AIRPODS_PRO(0x0E20, "AirPods Pro"),
    AIRPODS_PRO_2(0x1420, "AirPods Pro 2"),
    AIRPODS_PRO_2_USBC(0x2420, "AirPods Pro 2 (USB-C)"),
    AIRPODS_PRO_3(0x2720, "AirPods Pro 3"),
    UNKNOWN(null, "Unknown model");

    companion object {
        fun fromCode(code: Int): PodModel = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

package dev.greg.pods.proto.ble

/**
 * Decides whether an advertisement belongs to the user's own pair.
 *
 * AirPods advertise from rotating random addresses, and the two pods use different ones, so an
 * address cannot identify a pair. Instead: require the locked model (if any), require a minimum
 * signal, and reject anything clearly weaker than the strongest recent advertiser.
 */
class NearestPodsSelector(
    private val minRssi: Int = -70,
    private val marginDb: Int = 12,
    private val bestStaleMillis: Long = 4_000,
) {
    private var bestAddress: String? = null
    private var bestRssi = Int.MIN_VALUE
    private var bestAtMillis = 0L

    fun accept(address: String, rssi: Int, modelCode: Int, lockedModelCode: Int?, nowMillis: Long): Boolean {
        if (lockedModelCode != null && modelCode != lockedModelCode) return false
        if (rssi < minRssi) return false

        val bestIsStale = nowMillis - bestAtMillis > bestStaleMillis
        if (address == bestAddress || bestIsStale || rssi >= bestRssi) {
            bestAddress = address
            bestRssi = rssi
            bestAtMillis = nowMillis
            return true
        }
        return rssi >= bestRssi - marginDb
    }
}

package com.example.jonathan.testkiosk.kiosk

/**
 * Pure state machine that detects rapid taps inside a hidden corner hotspot to open
 * the internal administrator authentication prompt.
 *
 * Uses a sliding time window: once [requiredTaps] taps occur within [windowMillis],
 * [registerTap] returns `true` and resets its internal tap history.
 */
class SecretGestureDetector(
    val requiredTaps: Int = DEFAULT_REQUIRED_TAPS,
    val windowMillis: Long = DEFAULT_WINDOW_MILLIS
) {
    private val tapTimestamps = ArrayDeque<Long>()

    /**
     * Records a tap at [timestampMillis] and returns `true` if the secret gesture threshold
     * has been met within the sliding window.
     */
    fun registerTap(timestampMillis: Long): Boolean {
        // Evict taps older than the sliding window so slow/accidental taps never accumulate.
        while (tapTimestamps.isNotEmpty() && timestampMillis - tapTimestamps.first() > windowMillis) {
            tapTimestamps.removeFirst()
        }

        tapTimestamps.addLast(timestampMillis)

        if (tapTimestamps.size >= requiredTaps) {
            tapTimestamps.clear()
            return true
        }
        return false
    }

    /** Clears all recorded tap timestamps. */
    fun reset() {
        tapTimestamps.clear()
    }

    companion object {
        const val DEFAULT_REQUIRED_TAPS = 5
        const val DEFAULT_WINDOW_MILLIS = 3_000L
    }
}

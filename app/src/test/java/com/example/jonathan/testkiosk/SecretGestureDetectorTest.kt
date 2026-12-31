package com.example.jonathan.testkiosk

import com.example.jonathan.testkiosk.kiosk.SecretGestureDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SecretGestureDetector] verifying sliding-window tap thresholds and resets.
 */
class SecretGestureDetectorTest {

    @Test
    fun triggersAfterRequiredRapidTapsWithinWindow() {
        val detector = SecretGestureDetector(requiredTaps = 5, windowMillis = 3_000L)

        assertFalse(detector.registerTap(1_000L))
        assertFalse(detector.registerTap(1_400L))
        assertFalse(detector.registerTap(1_800L))
        assertFalse(detector.registerTap(2_200L))
        assertTrue(detector.registerTap(2_600L))
    }

    @Test
    fun doesNotTriggerWhenTapsExceedTimeWindow() {
        val detector = SecretGestureDetector(requiredTaps = 5, windowMillis = 3_000L)

        assertFalse(detector.registerTap(1_000L))
        assertFalse(detector.registerTap(2_000L))
        assertFalse(detector.registerTap(3_000L))
        assertFalse(detector.registerTap(4_000L))
        // At 4_500ms, the first tap at 1_000ms has expired (4_500 - 1_000 = 3_500 > 3_000).
        assertFalse(detector.registerTap(4_500L))
        // One more rapid tap completes 5 taps within [2_000..4_700].
        assertTrue(detector.registerTap(4_700L))
    }

    @Test
    fun resetsHistoryAfterTriggering() {
        val detector = SecretGestureDetector(requiredTaps = 3, windowMillis = 2_000L)

        assertFalse(detector.registerTap(100L))
        assertFalse(detector.registerTap(200L))
        assertTrue(detector.registerTap(300L))

        // Immediately after trigger, a single additional tap must not re-trigger.
        assertFalse(detector.registerTap(400L))
        assertFalse(detector.registerTap(500L))
        assertTrue(detector.registerTap(600L))
    }

    @Test
    fun manualResetClearsAccumulatedTaps() {
        val detector = SecretGestureDetector(requiredTaps = 3, windowMillis = 2_000L)

        assertFalse(detector.registerTap(100L))
        assertFalse(detector.registerTap(200L))
        detector.reset()
        assertFalse(detector.registerTap(300L))
    }
}

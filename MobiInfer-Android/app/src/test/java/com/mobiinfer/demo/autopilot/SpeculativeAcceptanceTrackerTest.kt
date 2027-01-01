package com.mobiinfer.demo.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeculativeAcceptanceTrackerTest {
    @Test
    fun stableAcceptanceDoesNotDisableSpeculation() {
        val tracker = SpeculativeAcceptanceTracker()
        val window = tracker.record(64, 32)
        assertEquals(0.5, window.rate, 1e-9)
        assertFalse(window.shouldDisable)
    }

    @Test
    fun lowAcceptanceAfterSixtyFourDraftTokensDisables() {
        val tracker = SpeculativeAcceptanceTracker()
        val window = tracker.record(64, 28)
        assertEquals(64, window.draftTokens)
        assertTrue(window.shouldDisable)
    }

    @Test
    fun windowKeepsNewestChunks() {
        val tracker = SpeculativeAcceptanceTracker()
        tracker.record(40, 20)
        tracker.record(40, 0)
        val window = tracker.record(40, 40)
        assertEquals(80, window.draftTokens)
        assertEquals(40, window.acceptedTokens)
        assertEquals(0.5, window.rate, 1e-9)
    }

    @Test
    fun oneWideRequestIsNeverDiscarded() {
        val tracker = SpeculativeAcceptanceTracker()
        val window = tracker.record(128, 10)
        assertEquals(128, window.draftTokens)
        assertTrue(window.shouldDisable)
    }
}

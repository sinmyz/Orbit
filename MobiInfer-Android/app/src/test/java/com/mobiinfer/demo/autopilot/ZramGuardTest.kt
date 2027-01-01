package com.mobiinfer.demo.autopilot

import org.junit.Assert.assertEquals
import org.junit.Test

class ZramGuardTest {
    @Test
    fun sustainedLowMemoryTriggersOnce() {
        val guard = ZramGuard()
        assertEquals(ZramAction.NONE, guard.observe(ZramSample(1_000, null)))
        assertEquals(ZramAction.NONE, guard.observe(ZramSample(1_000, null)))
        assertEquals(ZramAction.REDUCE_PREFETCH, guard.observe(ZramSample(1_000, null)))
        assertEquals(ZramAction.NONE, guard.observe(ZramSample(1_000, null)))
    }

    @Test
    fun recoveryRearmsGuard() {
        val guard = ZramGuard()
        repeat(3) { guard.observe(ZramSample(1_000, null)) }
        guard.observe(ZramSample(1_500, null))
        assertEquals(ZramAction.NONE, guard.observe(ZramSample(1_000, null)))
    }
}

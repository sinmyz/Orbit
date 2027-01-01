package com.mobiinfer.demo.autopilot

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionThermalGateTest {
    @Test
    fun coolDeviceStartsImmediately() {
        val gate = SessionThermalGate()
        assertEquals(ThermalGateVerdict.READY, gate.onReading(0, 37.0).verdict)
    }

    @Test
    fun hotDeviceWaitsAndReleasesBelow36() {
        val gate = SessionThermalGate()
        assertEquals(ThermalGateVerdict.WAIT, gate.onReading(0, 39.0).verdict)
        assertEquals(ThermalGateVerdict.WAIT, gate.onReading(5_000, 38.5).verdict)
        assertEquals(ThermalGateVerdict.READY_AFTER_WAIT, gate.onReading(6_000, 35.5).verdict)
    }

    @Test
    fun hotDeviceReleasesAfterMinimumWaitWhenBelowGate() {
        val gate = SessionThermalGate()
        assertEquals(ThermalGateVerdict.WAIT, gate.onReading(0, 39.0).verdict)
        assertEquals(ThermalGateVerdict.READY_AFTER_WAIT, gate.onReading(15_000, 37.5).verdict)
    }

    @Test
    fun hotDeviceReleasesAtMaximumWait() {
        val gate = SessionThermalGate()
        assertEquals(ThermalGateVerdict.WAIT, gate.onReading(0, 41.0).verdict)
        assertEquals(ThermalGateVerdict.READY_AFTER_WAIT, gate.onReading(30_000, 41.0).verdict)
    }

    @Test
    fun noNpuZoneIsANoOp() {
        val gate = SessionThermalGate()
        assertEquals(ThermalGateVerdict.READY, gate.onReading(0, null).verdict)
    }
}

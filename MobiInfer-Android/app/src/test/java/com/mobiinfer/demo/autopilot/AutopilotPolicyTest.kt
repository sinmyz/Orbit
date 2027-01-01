package com.mobiinfer.demo.autopilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AutopilotPolicyTest {
    private fun profile(
        ramMb: Int = 11_700,
        hexagon: Int? = 79,
    ) = AutopilotDeviceProfile(
        soc = "SM8750",
        hexagonVersion = hexagon,
        totalRamMb = ramMb,
        availableRamMb = 2_000,
        primeCores = 2,
        performanceCores = 6,
        efficiencyCores = 0,
        bigCoreMask = 0xFF,
        thermalZone = null,
        thermalTempC = null,
        dmaHeapAvailable = true,
        capturedAtMs = 1L,
    )

    @Test
    fun twelveGbV79DisablesElasticAndUses8000() {
        val plan = AutopilotPolicy.memoryPlan(profile(), maxBudgetMb = 8_100)
        assertNotNull(plan)
        assertFalse(plan!!.elasticResize)
        assertEquals(8000, plan.memoryBudgetMb)
        assertEquals("MEM_BUDGET_12GB_V79", plan.rule)
    }

    @Test
    fun sixteenGbV79Uses10800() {
        val plan = AutopilotPolicy.memoryPlan(profile(ramMb = 15_400), maxBudgetMb = 12_800)
        assertNotNull(plan)
        assertEquals(10800, plan!!.memoryBudgetMb)
        assertEquals("MEM_BUDGET_16GB_V79", plan.rule)
    }

    @Test
    fun budgetIsClampedToDeviceCeiling() {
        val plan = AutopilotPolicy.memoryPlan(profile(), maxBudgetMb = 7_900)
        assertEquals(7900, plan!!.memoryBudgetMb)
        assertEquals(8000, plan.requestedBudgetMb)
    }

    @Test
    fun newerHexagonLeavesBudgetAlone() {
        assertNull(AutopilotPolicy.memoryPlan(profile(hexagon = 81), maxBudgetMb = 8_100))
    }

    @Test
    fun threadPlanKeepsBigCoreMaskAndThreads() {
        val plan = AutopilotPolicy.threadPlan(profile())
        assertEquals(6, plan.prefillThreads)
        assertEquals(4, plan.decodeThreads)
        assertEquals(0xFFL, plan.affinityMask)
    }
}

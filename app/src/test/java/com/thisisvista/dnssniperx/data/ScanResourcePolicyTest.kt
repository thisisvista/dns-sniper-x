package com.thisisvista.dnssniperx.data

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScanResourcePolicyTest {
    @Test fun scanBatchSizeIsBoundedForFrequentThermalRechecks() {
        assertEquals(24, ScanResourcePolicy.MAX_SCAN_BATCH_SIZE)
        assertEquals(4, ScanResourcePolicy.batchSize(ScanSpeedMode.ECO))
        assertEquals(12, ScanResourcePolicy.batchSize(ScanSpeedMode.BALANCED))
        assertEquals(24, ScanResourcePolicy.batchSize(ScanSpeedMode.FAST))
    }
    @Test fun fastModeUsesTwelveWorkersWhenCoolAndCharged() {
        assertEquals(12, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 80, false, ScanSpeedMode.FAST))
    }
    @Test fun ecoModeCapsWorkersAtTwo() {
        assertEquals(2, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 80, false, ScanSpeedMode.ECO))
        assertEquals(2, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_LIGHT, 80, false, ScanSpeedMode.ECO))
    }
    @Test fun thermalStateCapsBelowFastCeiling() {
        assertEquals(4, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_LIGHT, 80, false, ScanSpeedMode.FAST))
        assertEquals(2, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_MODERATE, 80, false, ScanSpeedMode.FAST))
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_SEVERE, 80, false, ScanSpeedMode.FAST))
    }
    @Test fun batteryAndPowerSaveCapBelowFastCeiling() {
        assertEquals(12, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 45, false, ScanSpeedMode.FAST))
        assertEquals(12, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 30, false, ScanSpeedMode.FAST))
        assertEquals(2, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 29, false, ScanSpeedMode.FAST))
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 80, true, ScanSpeedMode.FAST))
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 15, false, ScanSpeedMode.FAST))
    }
    @Test fun speedModeParsingFallsBackToBalanced() {
        assertEquals(ScanSpeedMode.FAST, ScanSpeedMode.fromName("FAST"))
        assertEquals(ScanSpeedMode.BALANCED, ScanSpeedMode.fromName(null))
        assertEquals(ScanSpeedMode.BALANCED, ScanSpeedMode.fromName("bogus"))
    }
    @Test fun coolDeviceWithHealthyBatteryUsesFastButBoundedMode() {
        assertEquals(6, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 80, false))
    }
    @Test fun lightThermalStateUsesBalancedConcurrency() {
        assertEquals(4, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_LIGHT, 80, false))
    }
    @Test fun moderateThermalStateReducesConcurrency() {
        assertEquals(2, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_MODERATE, 80, false))
    }
    @Test fun severeThermalStateUsesMinimumConcurrency() {
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_SEVERE, 80, false))
    }
    @Test fun criticalThermalStateRequestsPause() {
        assertEquals(true, ScanResourcePolicy.shouldPauseForThermal(PowerManager.THERMAL_STATUS_CRITICAL))
    }
    @Test fun severeThermalStateDoesNotRequestCriticalPause() {
        assertEquals(false, ScanResourcePolicy.shouldPauseForThermal(PowerManager.THERMAL_STATUS_SEVERE))
    }
    @Test fun normalThermalStateDoesNotRequestPause() {
        assertEquals(false, ScanResourcePolicy.shouldPauseForThermal(PowerManager.THERMAL_STATUS_NONE))
    }
    @Test fun batterySaverUsesMinimumConcurrency() {
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 80, true))
    }
    @Test fun lowBatteryUsesMinimumConcurrency() {
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 15, false))
    }
    @Test fun batteryAtThirtyDoesNotCap() {
        assertEquals(6, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 30, false))
        assertEquals(2, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 29, false))
    }
    @Test fun unknownBatteryLevelUsesMinimumConcurrency() {
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, -1, false))
    }
    @Test fun invalidBatteryLevelUsesMinimumConcurrency() {
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 101, false))
    }
    @Test fun mediumBatteryKeepsBalancedConcurrency() {
        assertEquals(6, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 45, false))
    }
    @Test fun capReasonExplainsBatteryCap() {
        assertEquals(
            "battery low (29%)",
            ScanResourcePolicy.capReason(PowerManager.THERMAL_STATUS_NONE, 29, false, ScanSpeedMode.FAST)
        )
    }
    @Test fun capReasonExplainsHeatAndPowerSave() {
        assertEquals(
            "device hot",
            ScanResourcePolicy.capReason(PowerManager.THERMAL_STATUS_MODERATE, 80, false, ScanSpeedMode.FAST)
        )
        assertEquals(
            "power-save mode is on",
            ScanResourcePolicy.capReason(PowerManager.THERMAL_STATUS_NONE, 80, true, ScanSpeedMode.FAST)
        )
    }
    @Test fun capReasonIsNullAtFullCeiling() {
        assertNull(ScanResourcePolicy.capReason(PowerManager.THERMAL_STATUS_NONE, 80, false, ScanSpeedMode.FAST))
        assertNull(ScanResourcePolicy.capReason(PowerManager.THERMAL_STATUS_NONE, 30, false, ScanSpeedMode.FAST))
        // Eco ceiling is 2, so a cap of 2 is not a reduction.
        assertNull(ScanResourcePolicy.capReason(PowerManager.THERMAL_STATUS_MODERATE, 80, false, ScanSpeedMode.ECO))
    }
}

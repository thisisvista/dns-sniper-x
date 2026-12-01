package com.thisisvista.dnssniperx.data

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Test

class ScanResourcePolicyTest {
    @Test fun scanBatchSizeIsBoundedForFrequentThermalRechecks() {
        assertEquals(10, ScanResourcePolicy.MAX_SCAN_BATCH_SIZE)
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
    @Test fun mediumBatteryReducesConcurrency() {
        assertEquals(2, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 30, false))
    }
    @Test fun unknownBatteryLevelUsesMinimumConcurrency() {
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, -1, false))
    }
    @Test fun invalidBatteryLevelUsesMinimumConcurrency() {
        assertEquals(1, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 101, false))
    }
    @Test fun mediumBatteryKeepsBalancedConcurrency() {
        assertEquals(4, ScanResourcePolicy.recommendedParallelism(PowerManager.THERMAL_STATUS_NONE, 45, false))
    }
}

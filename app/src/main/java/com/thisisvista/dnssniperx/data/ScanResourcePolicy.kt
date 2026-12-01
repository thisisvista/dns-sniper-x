package com.thisisvista.dnssniperx.data

import android.os.PowerManager

/** Adaptive scan scheduling that favors throughput only while the device is cool. */
object ScanResourcePolicy {
    // Small batches ensure thermal and battery conditions are rechecked frequently.
    const val MAX_SCAN_BATCH_SIZE = 10

    fun shouldPauseForThermal(thermalStatus: Int): Boolean =
        thermalStatus >= PowerManager.THERMAL_STATUS_CRITICAL

    fun recommendedParallelism(
        thermalStatus: Int,
        batteryPercent: Int,
        powerSaveMode: Boolean
    ): Int {
        // Unknown battery readings are treated conservatively.
        if (powerSaveMode || batteryPercent !in 21..100) return 1

        return when {
            thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> 1
            thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE -> 2
            batteryPercent in 21..35 -> 2
            thermalStatus == PowerManager.THERMAL_STATUS_LIGHT -> 4
            batteryPercent in 36..50 -> 4
            else -> 6
        }
    }
}

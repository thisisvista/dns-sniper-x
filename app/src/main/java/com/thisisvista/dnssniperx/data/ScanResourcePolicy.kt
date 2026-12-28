package com.thisisvista.dnssniperx.data

import android.os.PowerManager

/** Adaptive scan scheduling that favors throughput only while the device is cool. */
object ScanResourcePolicy {
    // Batches stay small so thermal and battery conditions are rechecked
    // frequently; the largest batch (Fast) is still only 24 resolvers.
    const val MAX_SCAN_BATCH_SIZE = 24

    fun shouldPauseForThermal(thermalStatus: Int): Boolean =
        thermalStatus >= PowerManager.THERMAL_STATUS_CRITICAL

    /** About two batches' worth of workers per fetch, bounded for rechecks. */
    fun batchSize(mode: ScanSpeedMode): Int =
        (mode.workers * 2).coerceIn(4, MAX_SCAN_BATCH_SIZE)

    /**
     * Parallelism for the next batch. The user's [mode] sets the ceiling;
     * heat, low battery, and power-save mode always cap below it. With the
     * default Balanced mode this matches the previous fixed behavior.
     */
    fun recommendedParallelism(
        thermalStatus: Int,
        batteryPercent: Int,
        powerSaveMode: Boolean,
        mode: ScanSpeedMode = ScanSpeedMode.DEFAULT
    ): Int {
        // Unknown battery readings are treated conservatively.
        if (powerSaveMode || batteryPercent !in 21..100) return 1

        val adaptive = when {
            thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> 1
            thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE -> 2
            batteryPercent in 21..35 -> 2
            thermalStatus == PowerManager.THERMAL_STATUS_LIGHT -> 4
            batteryPercent in 36..50 -> 4
            else -> mode.workers
        }
        return minOf(adaptive, mode.workers)
    }
}

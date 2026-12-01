package com.thisisvista.dnssniperx.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** One resumable Network Discovery session; its candidates remain attributable across batches. */
@Entity(tableName = "discovery_runs")
data class DiscoveryRunEntity(
    @PrimaryKey val runId: String,
    val providerIds: String,
    val startedAt: Long,
    val completedAt: Long? = null
)

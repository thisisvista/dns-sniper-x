package com.thisisvista.dnssniperx.data

import androidx.room.Entity
import androidx.room.Index

/** Provider evidence captured in a specific discovery session. */
@Entity(
    tableName = "discovery_run_candidates",
    primaryKeys = ["runId", "address", "port", "providerId"],
    indices = [Index(value = ["runId"]), Index(value = ["address", "port"])]
)
data class DiscoveryRunCandidateEntity(
    val runId: String,
    val address: String,
    val port: Int = 53,
    val providerId: String,
    val asn: Int,
    val cidr: String,
    val discoveredAt: Long
)

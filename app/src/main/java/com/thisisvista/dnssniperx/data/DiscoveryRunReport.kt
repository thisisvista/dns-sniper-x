package com.thisisvista.dnssniperx.data

/** Aggregated outcome for one discovery session, calculated from later DNS scan history. */
data class DiscoveryRunReport(
    val runId: String,
    val providerIds: String,
    val startedAt: Long,
    val completedAt: Long?,
    val candidateCount: Int,
    val scannedCount: Int,
    val udpPassCount: Int,
    val tcpPassCount: Int,
    val bothPassCount: Int
)

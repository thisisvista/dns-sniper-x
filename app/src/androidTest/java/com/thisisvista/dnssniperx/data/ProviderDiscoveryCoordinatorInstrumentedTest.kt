package com.thisisvista.dnssniperx.data

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Database-only instrumentation coverage. Deliberately does not launch MainActivity:
 * this verifies persistence/reset behavior without involving Activity lifecycle teardown.
 */
@RunWith(AndroidJUnit4::class)
class ProviderDiscoveryCoordinatorInstrumentedTest {
    private val dao by lazy {
        ResolverDatabase.getInstance(
            InstrumentationRegistry.getInstrumentation().targetContext
        ).resolverDao()
    }

    @Before
    fun clearLocalDatabase() {
        ResolverDatabase.getInstance(
            InstrumentationRegistry.getInstrumentation().targetContext
        ).clearAllTables()
    }

    @Test
    fun resettingCollectionProgressPreservesDnsAndScanResults() = runBlocking {
        val endpoint = "203.0.113.53"
        dao.insertOrMergeSources(
            listOf(
                ResolverEntity(
                    address = endpoint,
                    source = "unit-test-source",
                    status = "PASS",
                    udpStatus = "PASS",
                    udpLatencyMs = 24,
                    tcpStatus = "FAIL",
                    tcpLatencyMs = null,
                    lastTestedAt = 1_800_000_000_000
                )
            )
        )
        dao.upsertProviderDiscoveryState(
            ProviderDiscoveryStateEntity(
                selectionKey = "mci,irancell",
                providerIds = "mci,irancell",
                nextOffset = 500,
                totalCandidates = 2_000,
                complete = false,
                updatedAt = 1_800_000_000_000,
                prefixSnapshotJson = "test-snapshot",
                snapshotFetchedAt = 1_800_000_000_000,
                iranAllocationRanges = 42
            )
        )

        ProviderDiscoveryCoordinator(dao).resetAll()

        assertEquals(1, dao.observeCount().first())
        val saved = dao.findByEndpoint(endpoint, 53)
        assertNotNull(saved)
        assertEquals("PASS", saved?.udpStatus)
        assertEquals("FAIL", saved?.tcpStatus)
        assertEquals(null, dao.getProviderDiscoveryState("mci,irancell"))
    }
    @Test
    fun discoveryReportCountsOnlyScansAfterCandidateWasFound() = runBlocking {
        val now = System.currentTimeMillis()
        dao.upsertDiscoveryRun(
            DiscoveryRunEntity(
                runId = "report-test",
                providerIds = "mci,irancell",
                startedAt = now,
                completedAt = now + 1_500
            )
        )
        dao.insertDiscoveryRunCandidates(
            listOf(
                DiscoveryRunCandidateEntity(
                    runId = "report-test",
                    address = "203.0.113.53",
                    providerId = "mci",
                    asn = 64500,
                    cidr = "203.0.113.0/24",
                    discoveredAt = now + 1_000
                ),
                DiscoveryRunCandidateEntity(
                    runId = "report-test",
                    address = "198.51.100.53",
                    providerId = "irancell",
                    asn = 64501,
                    cidr = "198.51.100.0/24",
                    discoveredAt = now + 1_000
                )
            )
        )

        // This older result must not be attributed to a candidate discovered later.
        dao.insertHistory(
            ScanHistoryEntity(
                resolverAddress = "198.51.100.53",
                resolverPort = 53,
                testedAt = now - 1_000,
                udpStatus = "PASS",
                udpLatencyMs = 20,
                tcpStatus = "PASS",
                tcpLatencyMs = 30,
                scanMode = "SCAN"
            )
        )
        // This later result belongs to the discovery session.
        dao.insertHistory(
            ScanHistoryEntity(
                resolverAddress = "203.0.113.53",
                resolverPort = 53,
                testedAt = now + 2_000,
                udpStatus = "PASS",
                udpLatencyMs = 25,
                tcpStatus = "PASS",
                tcpLatencyMs = 35,
                scanMode = "SCAN"
            )
        )

        val report = dao.observeRecentDiscoveryReports().first().first()
        assertEquals(2, report.candidateCount)
        assertEquals(1, report.scannedCount)
        assertEquals(1, report.udpPassCount)
        assertEquals(1, report.tcpPassCount)
        assertEquals(1, report.bothPassCount)
    }

}

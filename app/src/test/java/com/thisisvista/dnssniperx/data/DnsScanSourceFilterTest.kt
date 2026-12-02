package com.thisisvista.dnssniperx.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DnsScanSourceFilterTest {
    @Test
    fun newlySelectedFilterOverridesSavedFilterWhenResuming() {
        assertEquals(
            "MANUAL",
            DnsScanForegroundService.resolveSourceFilter(
                requestedFilter = "MANUAL",
                resumePrevious = true,
                savedFilter = "DISCOVERY"
            )
        )
    }

    @Test
    fun selectedPublicFilterOverridesSavedDiscoveryFilterWhenResuming() {
        assertEquals(
            "PUBLIC",
            DnsScanForegroundService.resolveSourceFilter(
                requestedFilter = "PUBLIC",
                resumePrevious = true,
                savedFilter = "DISCOVERY"
            )
        )
    }

    @Test
    fun savedFilterIsUsedWhenResumeRequestHasNoExplicitFilter() {
        assertEquals(
            "DISCOVERY",
            DnsScanForegroundService.resolveSourceFilter(
                requestedFilter = null,
                resumePrevious = true,
                savedFilter = "DISCOVERY"
            )
        )
    }

    @Test
    fun newScanDefaultsToAllWhenNoFilterWasProvided() {
        assertEquals(
            "ALL",
            DnsScanForegroundService.resolveSourceFilter(
                requestedFilter = null,
                resumePrevious = false,
                savedFilter = "DISCOVERY"
            )
        )
    }
}

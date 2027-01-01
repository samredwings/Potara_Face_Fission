package com.potara.facefission

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaResourceScopeTest {
    @Test fun closesResourcesInReverseOrderStoppingBeforeRelease() {
        val events = mutableListOf<String>()
        val scope = MediaResourceScope()
        scope.add(release = { events += "extractor-release" })
        scope.add(release = { events += "codec-release" }, stop = { events += "codec-stop" })
        scope.add(release = { events += "muxer-release" }, stop = { events += "muxer-stop" })
        scope.close()
        assertEquals(listOf("muxer-stop", "muxer-release", "codec-stop", "codec-release",
            "extractor-release"), events)
    }

    @Test fun oneVendorCleanupFailureDoesNotLeakTheRest() {
        val events = mutableListOf<String>()
        val scope = MediaResourceScope()
        scope.add(release = { events += "first" })
        scope.add(release = { events += "second"; error("vendor release failed") },
            stop = { error("vendor stop failed") })
        scope.close()
        assertEquals(listOf("second", "first"), events)
    }
}

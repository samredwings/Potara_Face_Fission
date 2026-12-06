package com.facefusion.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class BugReportMemoryTest {
    @Test fun formatsPssAndRssFromTheSystemExitRecord() {
        assertEquals(
            " pss=412384kB rss=520000kB",
            BugReport.formatExitMemory(pssKb = 412384L, rssKb = 520000L),
        )
    }

    @Test fun omitsUnavailableMemoryCountersIndependently() {
        assertEquals(" pss=123kB", BugReport.formatExitMemory(pssKb = 123L, rssKb = 0L))
        assertEquals(" rss=456kB", BugReport.formatExitMemory(pssKb = 0L, rssKb = 456L))
        assertEquals("", BugReport.formatExitMemory(pssKb = 0L, rssKb = 0L))
    }
}

package com.potara.facefission

import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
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
    @Test fun runLogSurvivesReportCompositionAfterActivityProcessStateIsLost() {
        val context = RuntimeEnvironment.getApplication()
        BugReport.beginRun(context, "video swap started")
        BugReport.appendRunLog(context, "progress 9/206; average 0.015 fps")
        BugReport.appendRunLog(context, "ms/frame detect 30.0 landmark 20.0 swap 64000.0")

        val report = BugReport.compose(context, "", "not measured", emptyList(), "Swapping…")
        assertTrue(report.contains("video swap started"))
        assertTrue(report.contains("progress 9/206"))
        assertTrue(report.contains("64000.0"))
    }

    @Test fun aNewRunReplacesThePreviousPersistedLog() {
        val context = RuntimeEnvironment.getApplication()
        BugReport.beginRun(context, "old run")
        BugReport.appendRunLog(context, "old frame")
        BugReport.beginRun(context, "new run")
        BugReport.appendRunLog(context, "new frame")

        val saved = BugReport.readRunLog(context)
        assertTrue(saved.contains("new run"))
        assertTrue(saved.contains("new frame"))
        assertEquals(false, saved.contains("old frame"))
    }

    @Test fun reportPrefersTimestampedPersistedLogOverInMemoryUiLog() {
        val context = RuntimeEnvironment.getApplication()
        BugReport.beginRun(context, "same-process operation")
        BugReport.appendRunLog(context, "timestamped native stage completed")

        val report = BugReport.compose(
            context, "stale in-memory UI log", "not measured", emptyList(), "Done"
        )
        assertTrue(report.contains("same-process operation"))
        assertTrue(report.contains("timestamped native stage completed"))
        assertEquals(false, report.contains("stale in-memory UI log"))
    }

    @Test fun persistedRunLogRemainsBoundedAndKeepsRecentEntries() {
        val context = RuntimeEnvironment.getApplication()
        BugReport.beginRun(context, "bounded log")
        repeat(150) { index ->
            BugReport.appendRunLog(context, "entry-$index:" + "x".repeat(400))
        }
        val saved = BugReport.readRunLog(context)
        assertTrue(saved.toByteArray(Charsets.UTF_8).size <= 48 * 1024)
        assertTrue(saved.contains("entry-149:"))
        assertEquals(false, saved.contains("entry-0:"))
    }

}

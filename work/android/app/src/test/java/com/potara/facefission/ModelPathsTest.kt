package com.potara.facefission

import android.content.Context
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ModelPathsTest {
    private lateinit var context: Context

    @Before fun clearPrefs() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ff_backend", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun autoLowMemoryIncludesEightGigabyteClassDevices() {
        val eightGbDeviceReportedBytes = (7.63 * 1024 * 1024 * 1024).toLong()
        assertTrue(ModelPaths.shouldEnableAutoLowMemory(false, eightGbDeviceReportedBytes))
        assertTrue(ModelPaths.shouldEnableAutoLowMemory(true, 12L * 1024 * 1024 * 1024))
        assertEquals(false, ModelPaths.shouldEnableAutoLowMemory(false, 8L * 1024 * 1024 * 1024))
    }

    @Test fun lowMemoryExplicitOverridesRoundTrip() {
        assertEquals("auto", ModelPaths.lowMemory(context))
        context.getSharedPreferences("ff_backend", Context.MODE_PRIVATE).edit().putString("low_memory", "on").commit()
        assertTrue(ModelPaths.lowMemoryOn(context))
        assertEquals("on", ModelPaths.lowMemory(context))
        context.getSharedPreferences("ff_backend", Context.MODE_PRIVATE).edit().putString("low_memory", "off").commit()
        assertEquals(false, ModelPaths.lowMemoryOn(context))
        assertEquals("off", ModelPaths.lowMemory(context))
    }

    @Test fun forcedBackendPersistsAndAutoIsEmpty() {
        assertEquals("", ModelPaths.forcedBackend(context))
        val prefs = context.getSharedPreferences("ff_backend", Context.MODE_PRIVATE)
        prefs.edit().putString("forced", "ncnn").commit()
        assertEquals("ncnn", ModelPaths.forcedBackend(context))
        prefs.edit().putString("forced", "qnn").commit()
        assertEquals("qnn", ModelPaths.forcedBackend(context))
        prefs.edit().putString("forced", "").commit()
        assertEquals("", ModelPaths.forcedBackend(context))
    }

    @Test fun rejectedTiersAreScopedToCurrentBuildAndNcnnModelMapIsExact() {
        val prefs = context.getSharedPreferences("ff_backend", Context.MODE_PRIVATE)
        prefs.edit().putStringSet("rejected_tiers", setOf("v79"))
            .putLong("rejected_tiers_build", -99L).commit()
        assertTrue(ModelPaths.rejectedTiers(context).isEmpty())
        assertEquals(listOf("yoloface_8n_b1.ncnn.param", "yoloface_8n_b1.ncnn.bin"), ModelPaths.filesFor("ncnn", "yoloface"))
        assertEquals(listOf("2dfan4_heatmaps.ncnn.param", "2dfan4_heatmaps.ncnn.bin"), ModelPaths.filesFor("ncnn", "fan2d"))
        assertEquals(listOf("arcface_w600k_r50_b1.ncnn.param", "arcface_w600k_r50_b1.ncnn.bin"), ModelPaths.filesFor("ncnn", "arcface"))
        assertEquals(listOf("hyperswap_1a_256_fp32.ncnn.param", "hyperswap_1a_256_fp32.ncnn.bin"), ModelPaths.filesFor("ncnn", "hyperswap"))
        assertTrue(ModelPaths.filesFor("ncnn", ModelPaths.LIVEPORTRAIT).isEmpty())
        assertTrue(ModelPaths.filesFor("ncnn", "edtalk").isEmpty())
    }
}

package com.potara.facefission

import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.lang.reflect.Modifier
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
class ApiServerWarmSourceTest {
    @Test fun sourceReferencePublishesBufferAndDimensionsAsOneVolatileSnapshot() {
        val context = RuntimeEnvironment.getApplication() as Context
        val server = ApiServer(context, allowLan = false, processingConsentGranted = { true }) {}
        val field = ApiServer::class.java.getDeclaredField("warmSource").apply {
            isAccessible = true
        }
        assertTrue("warmSource must be volatile", Modifier.isVolatile(field.modifiers))

        val snapshots = (1..64).map { marker ->
            ApiWarmSource(
                bgr = byteArrayOf(marker.toByte()),
                width = marker,
                height = marker * 3,
            )
        }
        val start = CountDownLatch(1)
        val failure = AtomicReference<String?>(null)
        val writer = thread(name = "warm-source-writer") {
            start.await()
            repeat(25_000) { index ->
                field.set(server, snapshots[index % snapshots.size])
            }
        }
        val reader = thread(name = "warm-source-reader") {
            start.await()
            repeat(25_000) {
                val snapshot = field.get(server) as ApiWarmSource? ?: return@repeat
                val marker = snapshot.bgr.single().toInt() and 0xff
                if (snapshot.width != marker || snapshot.height != marker * 3) {
                    val diagnostic = "torn source snapshot: buffer=" + marker +
                        " width=" + snapshot.width + " height=" + snapshot.height
                    failure.compareAndSet(null, diagnostic)
                    return@repeat
                }
            }
        }

        start.countDown()
        writer.join(5_000)
        reader.join(5_000)
        assertFalse("writer did not finish", writer.isAlive)
        assertFalse("reader did not finish", reader.isAlive)
        assertTrue(failure.get().orEmpty(), failure.get() == null)
    }
}

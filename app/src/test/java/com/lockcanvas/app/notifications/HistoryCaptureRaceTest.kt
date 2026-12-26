package com.lockcanvas.app.notifications

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.os.Process
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryCaptureRaceTest {
    @Suppress("DEPRECATION")
    @Test fun eraseChecksQueuedUpdatesNeverRecreatesAnActivePostingAndDoesNotStopCapture() {
        val service = Robolectric.buildService(CaptureService::class.java).create().get()
        val manager = shadowOf(requireNotNull(service.getSystemService(NotificationManager::class.java)))
        val keyguard = shadowOf(requireNotNull(service.getSystemService(KeyguardManager::class.java)))
        val store = CaptureStore.get(service)
        val pkg = "com.lockcanvas.fixture"
        var timestamp = System.currentTimeMillis() + 60_000
        fun post(id: Int, title: String) = StatusBarNotification(
            pkg, pkg, id, null, Process.myUid(), 1, 0,
            Notification.Builder(service, "fixture").setContentTitle(title).build(),
            Process.myUserHandle(), timestamp++,
        ).also { service.onNotificationPosted(it) }
        fun written(): CaptureState {
            val done = CountDownLatch(1)
            store.cleanup { done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            return store.state.value.also { assertFalse(it.failed) }
        }

        manager.setNotificationListenerAccessGranted(ComponentName(service, CaptureService::class.java), true)
        service.onListenerConnected()
        written()
        store.start(mapOf(pkg to true), 7)
        assertTrue(written().recording)
        val original = post(1, "配送中")
        val preview = written()
        post(1, "完了")
        store.deleteAll(preview.revision)
        val updated = written()
        assertEquals("完了", updated.rows.single().title)
        assertTrue(updated.recording)
        service.onNotificationRemoved(original)
        val late = written()
        assertTrue(late.rows.single().active)
        store.delete(late.rows.single().id, late.revision)
        assertTrue(written().rows.isEmpty())
        service.onNotificationRemoved(original)
        post(1, "消去後も掲載中")
        service.onNotificationRemoved(original)
        assertTrue(written().rows.isEmpty())
        val existing = post(1, "更新")
        post(2, "別の配達")
        val other = written()
        assertTrue(other.recording)
        assertEquals("別の配達", other.rows.single().title)
        service.onNotificationRemoved(existing)
        post(1, "再投稿")
        val both = written()
        assertEquals(listOf("再投稿", "別の配達"), both.rows.map { it.title })
        assertTrue(both.gaps.isEmpty())
        val window = TrendPeriod.WEEK.window(LocalDate.now())
        runBlocking {
            assertEquals(2, store.trends(both.revision, window)?.single()?.total)
            assertNull(store.trends(preview.revision, window))
            keyguard.setKeyguardLocked(true)
            assertNull(store.trends(both.revision, window))
            assertNull(store.page(both.revision) { true })
            assertNull(store.detail(both.rows.first().id))
            store.deleteAll(both.revision)
            assertEquals(2, written().counts.total)
            keyguard.setKeyguardLocked(false)
        }
    }
}

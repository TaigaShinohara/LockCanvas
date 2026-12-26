package com.lockcanvas.app.notifications

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.os.Process
import android.service.notification.StatusBarNotification
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CaptureServiceTest {
    @Suppress("DEPRECATION")
    @Test fun consentDeletionAndReauthorization() {
        val service = Robolectric.buildService(CaptureService::class.java).create().get()
        val manager = shadowOf(requireNotNull(service.getSystemService(NotificationManager::class.java)))
        val component = ComponentName(service, CaptureService::class.java)
        val store = CaptureStore.get(service)
        val pkg = "com.lockcanvas.fixture"
        var timestamp = System.currentTimeMillis() + 60_000
        fun post() = StatusBarNotification(
            pkg, pkg, 12, null, Process.myUid(), 1, 0,
            Notification.Builder(service, "delivery").setContentTitle("配送").build(),
            Process.myUserHandle(), timestamp++,
        )
        fun awaitWrites(): CaptureState {
            val done = CountDownLatch(1)
            store.cleanup { done.countDown() }
            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertFalse(store.state.value.failed)
            return store.state.value
        }

        manager.setNotificationListenerAccessGranted(component, true)
        service.onListenerConnected()
        val original = post()
        shadowOf(service).addActiveNotification(original)
        service.onNotificationPosted(original)
        assertTrue(awaitWrites().rows.isEmpty())

        store.start(mapOf(pkg to true), 7)
        assertTrue(awaitWrites().recording)
        service.onNotificationPosted(post())
        assertTrue(awaitWrites().rows.isEmpty())
        store.receive(service, original, 2) // old removal cannot release the updated posting
        val latestExisting = post()
        service.onNotificationPosted(latestExisting)
        assertTrue(awaitWrites().rows.isEmpty())
        store.receive(service, latestExisting, 2)
        val fresh = post()
        shadowOf(service).addActiveNotification(fresh)
        service.onNotificationPosted(fresh)
        val id = awaitWrites().rows.single().id

        val preview = store.state.value.revision
        store.hold(id)
        assertTrue(awaitWrites().rows.single().held)
        store.deleteAll(preview)
        assertTrue(awaitWrites().rows.single().held)
        store.stop()
        val stopped = awaitWrites()
        assertEquals(GapReason.MANUAL, stopped.gaps.single().reason)
        assertNull(stopped.sessionAt)
        service.onNotificationPosted(post())
        assertEquals(id, awaitWrites().rows.single().id)
        store.start(mapOf(pkg to true), 7)
        val resumed = awaitWrites()
        assertEquals(resumed.sessionAt, resumed.gaps.single().untilAt)
        assertNotNull(resumed.sessionAt)
        store.delete(id)
        assertTrue(awaitWrites().rows.isEmpty())
        service.onNotificationPosted(post())
        assertTrue(awaitWrites().rows.isEmpty())

        manager.setNotificationListenerAccessGranted(component, false)
        service.onListenerDisconnected()
        assertTrue(awaitWrites().gap)
        manager.setNotificationListenerAccessGranted(component, true)
        service.onListenerConnected()
        service.onNotificationPosted(post())
        val reconnected = awaitWrites()
        assertFalse(reconnected.recording)
        assertTrue(reconnected.rows.isEmpty())
    }
}

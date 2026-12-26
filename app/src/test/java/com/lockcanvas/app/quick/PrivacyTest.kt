package com.lockcanvas.app.quick

import android.app.Notification
import com.lockcanvas.app.ui.guide.StartPage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrivacyTest {
    @Test fun hiddenTodoHasNoTextLinesOrCompletionButtons() {
        val context = RuntimeEnvironment.getApplication()
        val items = List(5) { TodoItem("$it", "private-marker-$it") }
        val model = requireNotNull(QuickNotificationModel.todo(items, false))
        val notification = QuickNotifications.buildTodo(context, model)
        assertNotNull(notification.contentIntent)
        listOfNotNull(notification, notification.publicVersion).forEach {
            assertTrue(it.actions.isNullOrEmpty())
            assertNull(it.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES))
            assertFalse(it.extras.toString().contains("private-marker"))
        }
    }

    @Test fun onlyNewInstallWithoutDesignsStartsOnGuide() {
        assertEquals(StartPage.Guide, StartPage.initial(false, true))
        assertEquals(StartPage.Wallpaper, StartPage.initial(false, false))
        assertEquals(StartPage.Wallpaper, StartPage.initial(true, true))
        assertEquals(StartPage.Wallpaper, StartPage.initial(true, false))
    }
}

package com.lockcanvas.app.ui.history

import org.junit.Assert.*
import org.junit.Test

class SoundScopeTest {
    @Test fun onlyAnUnchangedLiveTypeAllowsTheNarrowAction() {
        assertTrue(sameChannel("delivery", "delivery", true))
        assertFalse(sameChannel("delivery", null, true))
        assertFalse(sameChannel("delivery", "ads", true))
        assertFalse(sameChannel("delivery", "delivery", false))
        assertFalse(sameChannel("", "", true))
    }
}

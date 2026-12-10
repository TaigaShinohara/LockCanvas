package com.lockcanvas.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records which classes and methods app startup uses, so they ship compiled ahead
 * of time instead of being interpreted on first launch. Run on a device or
 * emulator with API 33+ (or a rooted one with API 28+):
 *
 *   ./gradlew :app:generateBaselineProfile
 *
 * The result is written to app/src/release/generated/baselineProfiles/.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startup() = rule.collect(
        packageName = "com.lockcanvas.app",
        includeInStartupProfile = true,
    ) {
        pressHome()
        startActivityAndWait()
        device.waitForIdle()
    }
}

package com.handover.feature.onboarding.robolectric

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.testing.ui.ScreenTest
import com.handover.feature.onboarding.OnboardingScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The three introduction pages. See [ScreenTest]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w412dp-h915dp-xhdpi")
class OnboardingScreensRobolectricTest : ScreenTest() {
    @Test fun record() = draw("onboarding-1") { OnboardingScreen({}, {}, startPage = 0) }
    @Test fun scan() = draw("onboarding-2") { OnboardingScreen({}, {}, startPage = 1) }
    @Test fun confirm() = draw("onboarding-3") { OnboardingScreen({}, {}, startPage = 2) }
}

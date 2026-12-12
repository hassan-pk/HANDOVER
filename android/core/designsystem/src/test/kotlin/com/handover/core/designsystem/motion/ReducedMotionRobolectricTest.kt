package com.handover.core.designsystem.motion

import android.provider.Settings
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.handover.core.designsystem.theme.HandoverTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** `HandoverTheme` follows the system's animator duration scale (what CI sets to 0). */
@RunWith(AndroidJUnit4::class)
class ReducedMotionRobolectricTest {

    @get:Rule
    val compose = createComposeRule()

    private fun motionWithAnimatorScale(scale: Float): HandoverMotion {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        lateinit var motion: HandoverMotion
        compose.setContent { HandoverTheme { motion = HandoverTheme.motion } }
        compose.waitForIdle()
        return motion
    }

    @Test
    fun animatorScaleZeroMeansReducedMotion() {
        val motion = motionWithAnimatorScale(0f)
        assertTrue(motion.reduced)
        // Nothing bounces: spatial specs snap, fades are a short tween.
        assertTrue(motion.snappy<Float>() is SnapSpec<*>)
        assertTrue(motion.liquid<Float>() is SnapSpec<*>)
        assertFalse(motion.gentle<Float>() is SpringSpec<*>)
    }

    @Test
    fun normalAnimatorScaleMeansFullMotion() {
        val motion = motionWithAnimatorScale(1f)
        assertFalse(motion.reduced)
        val liquid = motion.liquid<Float>() as SpringSpec<Float>
        assertEquals(HandoverSprings.Liquid.dampingRatio, liquid.dampingRatio, 0f)
        assertEquals(HandoverSprings.Liquid.stiffness, liquid.stiffness, 0f)
    }

    @Test
    fun anExplicitChoiceWins() {
        lateinit var motion: HandoverMotion
        compose.setContent { HandoverTheme(reduceMotion = true) { motion = HandoverTheme.motion } }
        compose.waitForIdle()
        assertTrue(motion.reduced)
    }
}

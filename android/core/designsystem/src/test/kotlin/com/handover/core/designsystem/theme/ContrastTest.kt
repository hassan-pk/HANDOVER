package com.handover.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2.2 AA: 4.5:1 for text. */
class ContrastTest {

    private fun ratio(text: Color, background: Color): Float {
        val (dark, light) = listOf(text.luminance(), background.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun assertReadable(name: String, text: Color, background: Color) =
        assertTrue("$name: ${ratio(text, background)}", ratio(text, background) >= 4.5f)

    @Test
    fun `red text is readable on the page, on cards and on their buttons`() {
        assertReadable("page", Red600, White)
        assertReadable("card", Red600, Mist)
        assertReadable("raised in a card", Red600, LightBrandColors.quiet.compositeOver(Mist))
        assertReadable("error box", Red600, Red050)
        assertReadable("dark card", Red300, NightRaised)
        assertReadable("dark button on a card", Red300, DarkBrandColors.quiet.compositeOver(NightRaised))
    }

    @Test
    fun `quiet surfaces keep their words readable`() {
        assertReadable("light", Slate, LightBrandColors.quiet.compositeOver(Mist))
        assertReadable("dark", Fog, DarkBrandColors.quiet.compositeOver(NightRaised))
        assertReadable("dark field on a dialog", Fog, NightStrong)
    }

    @Test
    fun `white is readable on every glass button`() {
        listOf(Cobalt, CobaltDeep, Green600, Green700, Red600, Red950).forEach { field ->
            assertReadable("$field", White, Color.Black.copy(alpha = 0.18f).compositeOver(field))
        }
    }
}

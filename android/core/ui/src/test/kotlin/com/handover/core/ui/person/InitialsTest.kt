package com.handover.core.ui.person

import org.junit.Assert.assertEquals
import org.junit.Test

class InitialsTest {
    @Test fun initials() {
        assertEquals("AY", initialsOf("Amina Yusuf"))
        assertEquals("AY", initialsOf("  amina  bint  yusuf "))
        assertEquals("C", initialsOf("cher"))
        assertEquals("?", initialsOf("   "))
        assertEquals("ÖŞ", initialsOf("öz şahin"))
    }
}

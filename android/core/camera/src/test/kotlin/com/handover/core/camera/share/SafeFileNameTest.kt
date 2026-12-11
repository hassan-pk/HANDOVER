package com.handover.core.camera.share

import org.junit.Assert.assertEquals
import org.junit.Test

class SafeFileNameTest {
    @Test fun names() {
        assertEquals("LAP-0042", ShareableFiles.safeFileName("LAP-0042"))
        assertEquals("a_b_c", ShareableFiles.safeFileName("a/b\\c"))
        assertEquals("etc_passwd", ShareableFiles.safeFileName("../../etc/passwd"))
        assertEquals("asset", ShareableFiles.safeFileName("///", "asset"))
    }
}

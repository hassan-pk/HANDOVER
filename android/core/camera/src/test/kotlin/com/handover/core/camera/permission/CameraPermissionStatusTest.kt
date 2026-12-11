package com.handover.core.camera.permission

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraPermissionStatusTest {
    @Test fun statuses() {
        assertEquals(CameraPermissionStatus.Granted, cameraPermissionStatus(granted = true, shouldShowRationale = false, hasRequested = true))
        assertEquals(CameraPermissionStatus.NotRequested, cameraPermissionStatus(granted = false, shouldShowRationale = false, hasRequested = false))
        assertEquals(CameraPermissionStatus.Denied, cameraPermissionStatus(granted = false, shouldShowRationale = true, hasRequested = true))
        assertEquals(CameraPermissionStatus.Denied, cameraPermissionStatus(granted = false, shouldShowRationale = true, hasRequested = false))
        assertEquals(CameraPermissionStatus.PermanentlyDenied, cameraPermissionStatus(granted = false, shouldShowRationale = false, hasRequested = true))
    }
}

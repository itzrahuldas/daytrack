package com.example.daytrack.lock

import com.example.daytrack.MainActivity
import com.example.daytrack.ui.navigation.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraRouteTest {
    @Test
    fun cameraRoutesAreRecognised() {
        assertEquals("PLAN" to -1L, MainActivity.parseCameraRoute(Routes.camera(Routes.MODE_PLAN)))
        assertEquals("CHECKIN" to 42L, MainActivity.parseCameraRoute(Routes.camera(Routes.MODE_CHECKIN, 42)))
    }

    @Test
    fun otherRoutesAreNotCameraRoutes() {
        assertNull(MainActivity.parseCameraRoute(Routes.review("2026-12-15")))
        assertNull(MainActivity.parseCameraRoute(Routes.TODAY))
        assertNull(MainActivity.parseCameraRoute(null))
    }
}

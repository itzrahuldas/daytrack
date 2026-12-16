package com.example.daytrack.ocr

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs on the phone. Draws printed text into a bitmap (so no private photo is used) and reads it with the bundled
 * model. The app holds no INTERNET permission, so a pass also shows that recognition needs no network.
 */
class OcrEngineTest {
    @Test
    fun theAppHasNoNetworkPermission() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions?.toList().orEmpty()
        assertTrue(Manifest.permission.INTERNET !in requested)
        assertTrue(Manifest.permission.ACCESS_NETWORK_STATE !in requested)
    }

    @Test
    fun printedTextIsReadOnThePhoneWithTheBundledModel() = runBlocking {
        val bitmap = Bitmap.createBitmap(1080, 700, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 70f }
        canvas.drawText("Study DSA for two hours", 40f, 150f, paint)
        canvas.drawText("Call mom at 18:00", 40f, 300f, paint)
        canvas.drawText("Gym and groceries", 40f, 450f, paint)

        val engine = OcrEngine()
        try {
            val result = engine.recognize(bitmap)
            val text = result.text.lowercase()
            assertTrue("text was: ${result.text}", "dsa" in text)
            assertTrue("text was: ${result.text}", "groceries" in text)
            assertEquals(3, result.lineCount)
        } finally {
            engine.close()
        }
    }
}

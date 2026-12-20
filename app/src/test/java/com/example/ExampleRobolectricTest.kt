package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.engine.LocalModelRegistry
import com.example.engine.OcrStatus
import com.example.engine.OnnxPaddleOcrEngine
import com.example.engine.PerceptualHasher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name is localized Arabic Wave name`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("موجة", context.getString(R.string.app_name))
        assertEquals("تنوع أكثر، تكرار أقل.", context.getString(R.string.app_tagline))
    }

    @Test
    fun `local model registry inspects bundled offline ONNX assets and absent E5 model honestly`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val registry = LocalModelRegistry(context)
        val inventory = registry.inspectInventory()
        assertTrue(inventory.modelsDir.exists())
        assertTrue(inventory.hasLiteModel)
        assertTrue(inventory.hasPaddleOcr)
        assertFalse(inventory.hasE5Model)
    }

    @Test
    fun `perceptual hasher and OCR handle Android Bitmap locally in memory`() {
        val bmpA = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val bmpB = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        for (y in 0 until 32) {
            for (x in 0 until 32) {
                val shade = (255 - x * 7).coerceIn(0, 255)
                bmpA.setPixel(x, y, Color.rgb(shade, shade, shade))
                bmpB.setPixel(x, y, Color.rgb((shade - 2).coerceAtLeast(0), shade, shade))
            }
        }
        val hashA = PerceptualHasher.computeDHash(bmpA)
        val hashB = PerceptualHasher.computeDHash(bmpB)
        assertTrue(PerceptualHasher.isNearDuplicate(hashA, hashB))

        val ocr = OnnxPaddleOcrEngine(null, null)
        val ocrResult = ocr.extractText(bmpA)
        assertEquals(OcrStatus.MODEL_NOT_INSTALLED, ocrResult.status)

        bmpA.recycle()
        bmpB.recycle()
    }
}

package com.dshpet.tools

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.dshpet.capture.ScreenCaptureActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * On-device OCR for the "看看屏幕" / "截图识别" features.
 *
 * Desktop used RapidOCR with bundled PP-OCRv6 ONNX models (`_internal/resources/
 * rapidocr_models`). Those are ONNX and would need onnxruntime-android plus a
 * hand-written pre/post-processing pipeline; ML Kit's bundled Chinese recogniser
 * is the platform-native equivalent: same job, no model shipping, works offline,
 * and it handles rotated/mixed Chinese+Latin text the same way.
 */
object ScreenReader {

    private const val TAG = "ScreenReader"

    @Volatile private var warned = false

    fun requestProjection(ctx: Context) = ScreenCaptureActivity.request(ctx)

    /** Blocking OCR. Returns "" when nothing was recognised. */
    fun recognize(bitmap: Bitmap): String {
        val latch = CountDownLatch(1)
        var out = ""
        try {
            val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    out = result.text
                    latch.countDown()
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "OCR failed: ${e.message}")
                    latch.countDown()
                }
            latch.await(12, TimeUnit.SECONDS)
            recognizer.close()
        } catch (t: Throwable) {
            if (!warned) {
                warned = true
                Log.e(TAG, "OCR unavailable", t)
            }
        }
        return out.trim()
    }
}

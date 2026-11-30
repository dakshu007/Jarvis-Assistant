package com.jarvis.vision

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.pdf.PdfRenderer
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jarvis.core.security.PromptInjectionGuard
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

data class VisionExtractionResult(
    val extractedText: String,
    val barcodes: List<String>,
    val sanitizedPromptContext: String,
    val injectionFlagged: Boolean,
    val base64Jpeg: String? = null
)

@Singleton
class VisionProcessor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private var projectionResultCode: Int? = null
    private var projectionDataIntent: Intent? = null

    fun hasActiveScreenCaptureGrant(): Boolean =
        projectionResultCode == Activity.RESULT_OK && projectionDataIntent != null

    fun setScreenCaptureGrant(resultCode: Int, data: Intent?) {
        if (resultCode == Activity.RESULT_OK && data != null) {
            projectionResultCode = resultCode
            projectionDataIntent = data
        }
    }

    fun clearScreenCaptureGrant() {
        projectionResultCode = null
        projectionDataIntent = null
    }

    suspend fun analyzeUri(uri: Uri, includeBase64ForCloud: Boolean = false): Result<VisionExtractionResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val mime = context.contentResolver.getType(uri).orEmpty()
                if (mime.contains("pdf")) {
                    return@runCatching analyzePdf(uri)
                }
                val bmp = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)
                } ?: error("Unable to open image from URI.")
                analyzeBitmap(bmp, sourceLabel = "user_image", includeBase64ForCloud = includeBase64ForCloud)
            }
        }

    suspend fun analyzeBitmap(
        bitmap: Bitmap,
        sourceLabel: String = "vision_capture",
        includeBase64ForCloud: Boolean = false
    ): VisionExtractionResult = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val ocrText = runOcr(image)
        val barcodes = runBarcodes(image)
        val combined = buildString {
            if (ocrText.isNotBlank()) appendLine(ocrText)
            if (barcodes.isNotEmpty()) appendLine("Detected codes: ${barcodes.joinToString()}")
        }.trim()
        val sanitized = PromptInjectionGuard.wrapUntrustedData(sourceLabel, combined)
        val b64 = if (includeBase64ForCloud) encodeResizedJpeg(bitmap) else null

        VisionExtractionResult(
            extractedText = combined,
            barcodes = barcodes,
            sanitizedPromptContext = sanitized.wrappedText,
            injectionFlagged = sanitized.injectionDetected,
            base64Jpeg = b64
        )
    }

    suspend fun captureAndAnalyzeScreen(includeBase64ForCloud: Boolean = false): Result<VisionExtractionResult> =
        withContext(Dispatchers.IO) {
            val code = projectionResultCode
            val intent = projectionDataIntent
            if (code != Activity.RESULT_OK || intent == null) {
                return@withContext Result.failure(SecurityException("MediaProjection screen capture consent is required."))
            }

            runCatching {
                val mpm = context.getSystemService(MediaProjectionManager::class.java)
                    ?: error("MediaProjectionManager unavailable")
                val projection = mpm.getMediaProjection(code, intent)
                    ?: error("Failed to obtain MediaProjection session")

                val metrics = context.resources.displayMetrics
                val width = metrics.widthPixels.coerceAtMost(1080)
                val height = metrics.heightPixels.coerceAtMost(2400)
                val density = metrics.densityDpi

                val bitmap = suspendCancellableCoroutine<Bitmap> { cont ->
                    val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
                    val display = projection.createVirtualDisplay(
                        "JarvisVisionCapture",
                        width,
                        height,
                        density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.surface,
                        null,
                        Handler(Looper.getMainLooper())
                    )
                    reader.setOnImageAvailableListener({ r ->
                        val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                        try {
                            val plane = img.planes[0]
                            val rowStride = plane.rowStride
                            val pixelStride = plane.pixelStride
                            val rowPadding = rowStride - pixelStride * width
                            val rawBmp = Bitmap.createBitmap(
                                width + rowPadding / pixelStride,
                                height,
                                Bitmap.Config.ARGB_8888
                            )
                            rawBmp.copyPixelsFromBuffer(plane.buffer)
                            val cropped = Bitmap.createBitmap(rawBmp, 0, 0, width, height)
                            rawBmp.recycle()
                            if (cont.isActive) cont.resume(cropped)
                        } catch (t: Throwable) {
                            if (cont.isActive) cont.resumeWithException(t)
                        } finally {
                            img.close()
                            reader.setOnImageAvailableListener(null, null)
                            display?.release()
                            reader.close()
                            projection.stop()
                        }
                    }, Handler(Looper.getMainLooper()))
                }
                analyzeBitmap(bitmap, sourceLabel = "screen_capture", includeBase64ForCloud = includeBase64ForCloud)
            }
        }

    suspend fun extractPdfText(uri: Uri, maxPages: Int = 8): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            analyzePdf(uri, maxPages).extractedText
        }
    }

    private suspend fun analyzePdf(uri: Uri, maxPages: Int = 6): VisionExtractionResult {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: error("Unable to open PDF descriptor.")
        val builder = StringBuilder()
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val count = renderer.pageCount.coerceAtMost(maxPages)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val bmp = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val text = runOcr(InputImage.fromBitmap(bmp, 0))
                        bmp.recycle()
                        if (text.isNotBlank()) {
                            builder.appendLine("--- Page ${i + 1} ---")
                            builder.appendLine(text)
                        }
                    }
                }
            }
        }
        val raw = builder.toString().trim()
        val sanitized = PromptInjectionGuard.wrapUntrustedData("pdf_document", raw)
        return VisionExtractionResult(
            extractedText = raw,
            barcodes = emptyList(),
            sanitizedPromptContext = sanitized.wrappedText,
            injectionFlagged = sanitized.injectionDetected
        )
    }

    private suspend fun runOcr(image: InputImage): String = suspendCancellableCoroutine { cont ->
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        client.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result.text.orEmpty())
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume("")
            }
    }

    private suspend fun runBarcodes(image: InputImage): List<String> = suspendCancellableCoroutine { cont ->
        val scanner = BarcodeScanning.getClient()
        scanner.process(image)
            .addOnSuccessListener { list ->
                if (cont.isActive) cont.resume(list.mapNotNull { it.rawValue })
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private fun encodeResizedJpeg(bitmap: Bitmap): String {
        val maxSide = 1024
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
        val target = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else bitmap
        val out = ByteArrayOutputStream()
        target.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (target !== bitmap) target.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}

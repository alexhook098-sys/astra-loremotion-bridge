package com.astra.publicapp

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

/**
 * On-device smoke test for the RealSR JNI/Vulkan path.
 * Call from a worker thread. Model files are user-supplied, never downloaded here.
 */
object RealSrDiagnostics {
    data class Result(
        val success: Boolean,
        val gpuCount: Int,
        val inputWidth: Int,
        val inputHeight: Int,
        val outputWidth: Int,
        val outputHeight: Int,
        val outputFile: String?,
        val message: String
    )

    fun run(
        context: Context,
        paramFile: File,
        modelFile: File,
        scale: Int = 2,
        tileSize: Int = 128,
        tta: Boolean = false
    ): Result {
        var handle = 0L
        var input: Bitmap? = null
        var output: Bitmap? = null
        var gpuCount = 0
        val width = 96
        val height = 96

        try {
            require(scale == 2 || scale == 4) { "Scale must be 2 or 4." }
            require(tileSize in 32..256) { "Tile size must be 32..256." }
            require(paramFile.isFile && paramFile.canRead() && paramFile.length() > 0L) {
                "Model .param file is missing or unreadable."
            }
            require(modelFile.isFile && modelFile.canRead() && modelFile.length() > 0L) {
                "Model .bin file is missing or unreadable."
            }

            gpuCount = RealSrNative.nativeGpuCount()
            check(gpuCount > 0) { "No Vulkan GPU detected by NCNN." }

            input = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val r = (x * 255 / (width - 1)) and 0xff
                    val g = (y * 255 / (height - 1)) and 0xff
                    val b = ((x + y) * 255 / (width + height - 2)) and 0xff
                    pixels[y * width + x] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            input.setPixels(pixels, 0, width, 0, 0, width, height)
            output = Bitmap.createBitmap(width * scale, height * scale, Bitmap.Config.ARGB_8888)

            handle = RealSrNative.nativeCreate(
                paramFile.absolutePath, modelFile.absolutePath, scale, tileSize, tta
            )
            check(handle != 0L) { "RealSR returned an empty session handle." }
            check(RealSrNative.nativeUpscale(handle, input, output)) {
                "RealSR native inference returned false."
            }

            val outputFile = File(context.filesDir, "realsr_diagnostic_x" + scale + ".png")
            FileOutputStream(outputFile).use { stream ->
                check(output.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    "Could not encode diagnostic PNG."
                }
                stream.flush()
            }
            check(outputFile.isFile && outputFile.length() > 0L) {
                "Diagnostic output file was not created."
            }

            return Result(
                true, gpuCount, width, height, width * scale, height * scale,
                outputFile.absolutePath, "Vulkan + NCNN + RealSR inference passed."
            )
        } catch (error: Throwable) {
            return Result(
                false, gpuCount, width, height, width * scale, height * scale,
                null, error.message ?: error.javaClass.simpleName
            )
        } finally {
            if (handle != 0L) {
                try { RealSrNative.nativeDestroy(handle) } catch (_: Throwable) { }
            }
            input?.recycle()
            output?.recycle()
        }
    }
}

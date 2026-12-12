package com.astra.lirarife

import android.graphics.Bitmap

/** JNI bridge to the native RIFE v4.6 engine. */
object NativeRife {
    private var loaded = false

    init {
        try {
            System.loadLibrary("lirarife_native")
            loaded = true
        } catch (_: UnsatisfiedLinkError) {
            loaded = false
        }
    }

    external fun nativeBackendInfo(): String

    /** Writes the midpoint frame into outputBitmap. Returns 0 on success. */
    external fun nativeInterpolateMidpoint(
        startBitmap: Bitmap,
        endBitmap: Bitmap,
        outputBitmap: Bitmap,
        modelDirectory: String
    ): Int

    fun backendInfo(): String =
        if (loaded) nativeBackendInfo()
        else "Нативная библиотека не загрузилась. Проверь ABI arm64-v8a."

    fun interpolateMidpoint(
        startBitmap: Bitmap,
        endBitmap: Bitmap,
        outputBitmap: Bitmap,
        modelDirectory: String
    ): Int {
        if (!loaded) return -109
        return nativeInterpolateMidpoint(startBitmap, endBitmap, outputBitmap, modelDirectory)
    }
}

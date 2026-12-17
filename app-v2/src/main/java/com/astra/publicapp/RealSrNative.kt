package com.astra.publicapp

import android.graphics.Bitmap

/** JNI bridge to the locally packaged RealSR + NCNN Vulkan engine. */
object RealSrNative {
    init { System.loadLibrary("astra_realsr") }
    @JvmStatic external fun nativeGpuCount(): Int
    @JvmStatic external fun nativeCreate(paramPath: String, modelPath: String, scale: Int, tileSize: Int, tta: Boolean): Long
    @JvmStatic external fun nativeUpscale(handle: Long, input: Bitmap, output: Bitmap): Boolean
    @JvmStatic external fun nativeDestroy(handle: Long)
}

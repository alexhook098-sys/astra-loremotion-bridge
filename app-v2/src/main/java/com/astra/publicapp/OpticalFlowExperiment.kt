package com.astra.publicapp

import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import org.opencv.video.Video

/**
 * Experimental, on-device optical-flow analysis.
 *
 * Measures average pixel displacement between two same-sized frames.
 * It does not modify or encode video. Call from a worker thread.
 * OpenCV is loaded locally from the APK; no network access is used.
 */
object OpticalFlowExperiment {
    @JvmStatic
    fun isAvailable(): Boolean = OpenCVLoader.initLocal()

    /** Returns mean optical-flow magnitude in pixels per frame, or null
     * when OpenCV cannot initialize or the input frames are incompatible.
     */
    @JvmStatic
    fun meanMotionPixels(previous: Bitmap, current: Bitmap): Double? {
        if (previous.isRecycled || current.isRecycled) return null
        if (previous.width != current.width || previous.height != current.height) return null
        if (previous.width < 2 || previous.height < 2) return null
        if (!OpenCVLoader.initLocal()) return null

        val previousRgba = Mat()
        val currentRgba = Mat()
        val previousGray = Mat()
        val currentGray = Mat()
        val flow = Mat()
        val magnitude = Mat()
        val components = ArrayList<Mat>(2)

        return try {
            Utils.bitmapToMat(previous, previousRgba)
            Utils.bitmapToMat(current, currentRgba)
            Imgproc.cvtColor(previousRgba, previousGray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.cvtColor(currentRgba, currentGray, Imgproc.COLOR_RGBA2GRAY)
            Video.calcOpticalFlowFarneback(previousGray, currentGray, flow, 0.5, 3, 15, 3, 5, 1.2, 0)
            Core.split(flow, components)
            if (components.size < 2) null else {
                Core.magnitude(components[0], components[1], magnitude)
                Core.mean(magnitude).`val`[0]
            }
        } catch (_: Exception) {
            null
        } finally {
            previousRgba.release()
            currentRgba.release()
            previousGray.release()
            currentGray.release()
            flow.release()
            magnitude.release()
            components.forEach { it.release() }
        }
    }
}

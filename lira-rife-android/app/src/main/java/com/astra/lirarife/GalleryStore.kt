package com.astra.lirarife

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

/** Persistent private library. Each frame is committed separately. */
object GalleryStore {
    fun root(context: Context): File =
        File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES), "LIRA RIFE").apply { mkdirs() }

    fun generationDir(context: Context, generationId: String): File =
        File(root(context), safeName(generationId)).apply { mkdirs() }

    fun saveFrame(context: Context, bitmap: Bitmap, generationId: String, frameIndex: Int): File {
        require(frameIndex >= 0)
        val target = File(generationDir(context, generationId), "frame_%04d.jpg".format(frameIndex))
        val temp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temp).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out))
            out.fd.sync()
        }
        check(temp.renameTo(target)) { "Could not commit frame " + target.name }
        return target
    }

    fun saveFrame(context: Context, encodedImage: ByteArray, generationId: String, frameIndex: Int): File {
        val bitmap = BitmapFactory.decodeByteArray(encodedImage, 0, encodedImage.size) ?: error("Invalid frame image")
        return try { saveFrame(context, bitmap, generationId, frameIndex) } finally { bitmap.recycle() }
    }

    fun saveVideo(context: Context, source: File, generationId: String): File {
        require(source.isFile) { "Video source does not exist" }
        val target = File(generationDir(context, generationId), "LIRA_" + safeName(generationId) + ".mp4")
        source.copyTo(target, overwrite = true)
        return target
    }

    fun allItems(context: Context): List<File> =
        root(context).walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "mp4") }
            .sortedByDescending { it.lastModified() }.toList()

    private fun safeName(value: String) =
        value.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64).ifBlank { "generation" }
}

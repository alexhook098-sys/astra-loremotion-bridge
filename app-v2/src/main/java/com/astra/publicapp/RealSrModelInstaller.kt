package com.astra.publicapp

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Installs bundled RealSR model assets into app-private storage.
 * A complete, hash-verified pair is published atomically; partial installs are discarded.
 */
object RealSrModelInstaller {
    private const val VERSION = "realsr-models-v1"
    private val files = listOf(
        ModelFile("models-Real-x2/x2.param", "b88ff4f00ebf019a7fdac17fdd45a7fd3665d37509efc5baf2e4da2e24420a04"),
        ModelFile("models-Real-x2/x2.bin", "548a36f9c3f4ab8da56cd3b13badf23968bee207b396dad14d04b830e5f2ab2d"),
        ModelFile("models-Real-x4/x4.param", "850a248e7c14c27e5bd8cf7265113a9441036a7db63963bb8aa5169d788a435e"),
        ModelFile("models-Real-x4/x4.bin", "548a36f9c3f4ab8da56cd3b13badf23968bee207b396dad14d04b830e5f2ab2d")
    )
    private data class ModelFile(val path: String, val sha256: String)

    fun modelRoot(context: Context): File = File(context.filesDir, "realsr/models")

    fun isInstalled(context: Context): Boolean {
        val root = modelRoot(context)
        return files.all { entry ->
            val file = File(root, entry.path)
            file.isFile && file.length() > 0L && sha256(file) == entry.sha256
        }
    }

    @Synchronized
    fun install(context: Context): File {
        val destination = modelRoot(context)
        if (isInstalled(context)) return destination

        val staging = File(context.filesDir, "realsr/.installing").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            files.forEach { entry ->
                val target = File(staging, entry.path)
                target.parentFile?.mkdirs()
                context.assets.open("realsr/${entry.path}").use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
                check(sha256(target) == entry.sha256) {
                    "Контрольная сумма модели не совпала: ${entry.path}"
                }
            }
            val finalRoot = File(context.filesDir, "realsr/models")
            finalRoot.deleteRecursively()
            check(staging.renameTo(finalRoot)) { "Не удалось установить модели RealSR." }
            return finalRoot
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

package com.astra.publicapp

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Downloads the public, versioned RealSR model archive once, verifies the archive and
 * every model, then atomically publishes a complete install in app-private storage.
 */
object RealSrModelInstaller {
    private const val VERSION = "realsr-models-v1"
    private const val ARCHIVE_URL =
        "https://github.com/alexhook098-sys/astra-loremotion-bridge/releases/download/realsr-models-v1/astra_esrgan_package.zip"
    private const val ARCHIVE_SHA256 =
        "a83fc7a27d149230972e310c664b10b353945edd469686bda63aa9dff3ef4a70"
    private const val MAX_ARCHIVE_BYTES = 20L * 1024L * 1024L

    private val files = listOf(
        ModelFile("models-Real-x2/x2.param", "b88ff4f00ebf019a7fdac17fdd45a7fd3665d37509efc5baf2e4da2e24420a04"),
        ModelFile("models-Real-x2/x2.bin", "548a36f9c3f4ab8da56cd3b13badf23968bee207b396dad14d04b830e5f2ab2d"),
        ModelFile("models-Real-x4/x4.param", "850a248e7c14c27e5bd8cf7265113a9441036a7db63963bb8aa5169d788a435e"),
        ModelFile("models-Real-x4/x4.bin", "548a36f9c3f4ab8da56cd3b13badf23968bee207b396dad14d04b830e5f2ab2d")
    )
    private data class ModelFile(val path: String, val sha256: String)

    fun modelRoot(context: Context): File = File(context.filesDir, "realsr/models")

    fun isInstalled(context: Context): Boolean {
        val marker = File(context.filesDir, "realsr/$VERSION.complete")
        val root = modelRoot(context)
        return marker.isFile && files.all { entry ->
            val file = File(root, entry.path)
            file.isFile && file.length() > 0L && sha256(file) == entry.sha256
        }
    }

    @Synchronized
    fun install(context: Context): File {
        if (isInstalled(context)) return modelRoot(context)

        val base = File(context.filesDir, "realsr").apply { mkdirs() }
        val archive = File(base, "$VERSION.download")
        val staging = File(base, ".installing").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            downloadArchive(archive)
            check(sha256(archive) == ARCHIVE_SHA256) {
                "Контрольная сумма архива RealSR не совпала."
            }

            val extracted = HashSet<String>()
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val normalized = entry.name.replace('\\', '/')
                        val model = files.firstOrNull { normalized == it.path || normalized.endsWith("/" + it.path) }
                        if (model != null) {
                            check(extracted.add(model.path)) { "В архиве повторяется файл модели: ${model.path}" }
                            val target = File(staging, model.path)
                            target.parentFile?.mkdirs()
                            FileOutputStream(target).use { output ->
                                zip.copyTo(output)
                                output.fd.sync()
                            }
                            check(sha256(target) == model.sha256) {
                                "Контрольная сумма модели не совпала: ${model.path}"
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            check(extracted.size == files.size) { "В архиве отсутствуют некоторые модели RealSR." }

            val destination = modelRoot(context)
            val old = File(base, ".previous")
            old.deleteRecursively()
            if (destination.exists()) check(destination.renameTo(old)) { "Не удалось сохранить предыдущую установку RealSR." }
            if (!staging.renameTo(destination)) {
                if (old.exists()) old.renameTo(destination)
                error("Не удалось установить модели RealSR.")
            }
            File(base, "$VERSION.complete").writeText(ARCHIVE_SHA256)
            old.deleteRecursively()
            archive.delete()
            return destination
        } catch (error: Throwable) {
            staging.deleteRecursively()
            archive.delete()
            throw error
        }
    }

    private fun downloadArchive(destination: File) {
        val connection = (URL(ARCHIVE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ASTRA-Android/2")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Не удалось скачать модели RealSR (HTTP ${connection.responseCode})."
            }
            val declared = connection.contentLengthLong
            check(declared <= MAX_ARCHIVE_BYTES) { "Архив RealSR превышает допустимый размер." }
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= MAX_ARCHIVE_BYTES) { "Архив RealSR превышает допустимый размер." }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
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

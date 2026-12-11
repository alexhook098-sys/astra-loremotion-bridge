package com.astra.lirarife

/**
 * JNI/Vulkan diagnostic bridge.
 * This is deliberately a capability probe, not a frame interpolator yet.
 */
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

    fun backendInfo(): String =
        if (loaded) nativeBackendInfo()
        else "Нативная библиотека не загрузилась. Проверь ABI arm64-v8a."
}

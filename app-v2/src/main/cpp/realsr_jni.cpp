#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>

#include <algorithm>
#include <cstdint>
#include <limits>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "realsr.h"
#include "gpu.h"

#define LOG_TAG "ASTRA-RealSR"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
constexpr uint64_t kMaxPixels = 24ull * 1000ull * 1000ull;
constexpr uint64_t kMaxOutputBytes = 256ull * 1024ull * 1024ull;

std::mutex g_gpu_mutex;
bool g_gpu_initialized = false;
int g_gpu_count = 0;

void throwJava(JNIEnv* env, const char* type, const std::string& message) {
    jclass cls = env->FindClass(type);
    if (cls) env->ThrowNew(cls, message.c_str());
}

bool ensureGpu(JNIEnv* env) {
    std::lock_guard<std::mutex> lock(g_gpu_mutex);
    if (!g_gpu_initialized) {
        ncnn::create_gpu_instance();
        g_gpu_count = ncnn::get_gpu_count();
        g_gpu_initialized = true;
    }
    if (g_gpu_count <= 0) {
        throwJava(env, "java/lang/UnsupportedOperationException",
                  "На устройстве не обнаружен Vulkan GPU для RealSR.");
        return false;
    }
    return true;
}

struct Session {
    std::mutex mutex;
    std::unique_ptr<RealSR> engine;
    int scale = 0;
};

bool bitmapInfo(JNIEnv* env, jobject bitmap, AndroidBitmapInfo& info, uint64_t maxPixels) {
    if (!bitmap) {
        throwJava(env, "java/lang/IllegalArgumentException", "Bitmap is null.");
        return false;
    }
    const int rc = AndroidBitmap_getInfo(env, bitmap, &info);
    if (rc != ANDROID_BITMAP_RESULT_SUCCESS || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        throwJava(env, "java/lang/IllegalArgumentException",
                  "RealSR accepts only RGBA_8888 bitmaps.");
        return false;
    }
    if (info.width == 0 || info.height == 0 ||
        static_cast<uint64_t>(info.width) * info.height > maxPixels) {
        throwJava(env, "java/lang/IllegalArgumentException", "Image dimensions exceed the safe limit.");
        return false;
    }
    return true;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_astra_publicapp_RealSrNative_nativeCreate(
        JNIEnv* env, jclass, jstring paramPath, jstring modelPath,
        jint scale, jint tileSize, jboolean tta) {
    if (scale != 2 && scale != 4) {
        throwJava(env, "java/lang/IllegalArgumentException", "Scale must be 2 or 4.");
        return 0;
    }
    if (tileSize < 32 || tileSize > 256) {
        throwJava(env, "java/lang/IllegalArgumentException", "Tile size must be 32..256.");
        return 0;
    }
    if (!paramPath || !modelPath || !ensureGpu(env)) return 0;

    const char* p = env->GetStringUTFChars(paramPath, nullptr);
    const char* m = env->GetStringUTFChars(modelPath, nullptr);
    if (!p || !m) {
        if (p) env->ReleaseStringUTFChars(paramPath, p);
        if (m) env->ReleaseStringUTFChars(modelPath, m);
        return 0;
    }
    const std::string param(p), model(m);
    env->ReleaseStringUTFChars(paramPath, p);
    env->ReleaseStringUTFChars(modelPath, m);

    const int gpuId = ncnn::get_default_gpu_index();
    if (gpuId < 0 || gpuId >= g_gpu_count) {
        throwJava(env, "java/lang/UnsupportedOperationException", "Vulkan GPU index is unavailable.");
        return 0;
    }

    auto session = std::make_unique<Session>();
    session->engine = std::make_unique<RealSR>(gpuId, tta == JNI_TRUE, 2);
    const int loaded = session->engine->load(param, model);
    if (loaded != 0) {
        throwJava(env, "java/lang/IllegalStateException",
                  "RealSR model load failed (code " + std::to_string(loaded) + ").");
        return 0;
    }
    session->scale = scale;
    session->engine->scale = scale;
    session->engine->tilesize = tileSize;
    session->engine->prepadding = 10;
    return reinterpret_cast<jlong>(session.release());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_astra_publicapp_RealSrNative_nativeUpscale(
        JNIEnv* env, jclass, jlong handle, jobject inputBitmap, jobject outputBitmap) {
    auto* session = reinterpret_cast<Session*>(handle);
    if (!session || !session->engine) {
        throwJava(env, "java/lang/IllegalStateException", "RealSR session is not initialized.");
        return JNI_FALSE;
    }

    std::lock_guard<std::mutex> sessionLock(session->mutex);
    AndroidBitmapInfo inInfo{}, outInfo{};
    if (!bitmapInfo(env, inputBitmap, inInfo, kMaxPixels) ||\n        !bitmapInfo(env, outputBitmap, outInfo, kMaxOutputBytes / 4ull)) return JNI_FALSE;

    const uint64_t outW = static_cast<uint64_t>(inInfo.width) * session->scale;
    const uint64_t outH = static_cast<uint64_t>(inInfo.height) * session->scale;
    if (outW != outInfo.width || outH != outInfo.height ||
        outW * outH * 4ull > kMaxOutputBytes) {
        throwJava(env, "java/lang/IllegalArgumentException", "Output bitmap size mismatch or memory limit exceeded.");
        return JNI_FALSE;
    }

    void* inPixels = nullptr;
    void* outPixels = nullptr;
    if (AndroidBitmap_lockPixels(env, inputBitmap, &inPixels) != ANDROID_BITMAP_RESULT_SUCCESS || !inPixels) {
        throwJava(env, "java/lang/IllegalStateException", "Could not lock input bitmap.");
        return JNI_FALSE;
    }
    if (AndroidBitmap_lockPixels(env, outputBitmap, &outPixels) != ANDROID_BITMAP_RESULT_SUCCESS || !outPixels) {
        AndroidBitmap_unlockPixels(env, inputBitmap);
        throwJava(env, "java/lang/IllegalStateException", "Could not lock output bitmap.");
        return JNI_FALSE;
    }

    bool success = false;
    try {
        const size_t inStride = inInfo.stride;
        std::vector<unsigned char> packedInput(static_cast<size_t>(inInfo.width) * inInfo.height * 4u);
        for (uint32_t y = 0; y < inInfo.height; ++y) {
            const auto* src = static_cast<const unsigned char*>(inPixels) + y * inStride;
            auto* dst = packedInput.data() + static_cast<size_t>(y) * inInfo.width * 4u;
            std::copy(src, src + static_cast<size_t>(inInfo.width) * 4u, dst);
        }

        std::vector<unsigned char> packedOutput(static_cast<size_t>(outW * outH * 4ull));
        ncnn::Mat input(static_cast<int>(inInfo.width), static_cast<int>(inInfo.height),
                        packedInput.data(), 4u, 4);
        ncnn::Mat output(static_cast<int>(outW), static_cast<int>(outH),
                         packedOutput.data(), 4u, 4);

        const int rc = session->engine->process(input, output);
        if (rc != 0) {
            throwJava(env, "java/lang/IllegalStateException",
                      "RealSR inference failed (code " + std::to_string(rc) + ").");
        } else {
            const size_t outStride = outInfo.stride;
            for (uint32_t y = 0; y < outInfo.height; ++y) {
                const auto* src = packedOutput.data() + static_cast<size_t>(y) * outInfo.width * 4u;
                auto* dst = static_cast<unsigned char*>(outPixels) + y * outStride;
                std::copy(src, src + static_cast<size_t>(outInfo.width) * 4u, dst);
            }
            success = true;
        }
    } catch (const std::bad_alloc&) {
        throwJava(env, "java/lang/OutOfMemoryError", "Not enough memory for RealSR image buffers.");
    } catch (...) {
        throwJava(env, "java/lang/RuntimeException", "Unexpected native RealSR failure.");
    }

    AndroidBitmap_unlockPixels(env, outputBitmap);
    AndroidBitmap_unlockPixels(env, inputBitmap);
    return success ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_astra_publicapp_RealSrNative_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    auto* session = reinterpret_cast<Session*>(handle);
    delete session;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_astra_publicapp_RealSrNative_nativeGpuCount(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(g_gpu_mutex);
    if (!g_gpu_initialized) {
        ncnn::create_gpu_instance();
        g_gpu_count = ncnn::get_gpu_count();
        g_gpu_initialized = true;
    }
    return g_gpu_count;
}

#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <vulkan/vulkan.h>
#include <string>
#include <sstream>
#include <vector>
#include <cstring>
#include <unistd.h>

#include "net.h"
#include "gpu.h"
#include "rife.h"

#define LOG_TAG "LiraRifeJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

extern "C" JNIEXPORT jstring JNICALL
Java_com_astra_lirarife_NativeRife_nativeBackendInfo(JNIEnv* env, jobject /* thiz */) {
    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    VkInstance instance = VK_NULL_HANDLE;
    if (vkCreateInstance(&createInfo, nullptr, &instance) != VK_SUCCESS) {
        return env->NewStringUTF("JNI подключён; Vulkan instance создать не удалось.");
    }
    uint32_t deviceCount = 0;
    VkResult enumerateResult = vkEnumeratePhysicalDevices(instance, &deviceCount, nullptr);
    std::ostringstream info;
    info << "JNI готов · Vulkan 1.0 · GPU: ";
    if (enumerateResult != VK_SUCCESS || deviceCount == 0) {
        info << "не обнаружен";
    } else {
        std::vector<VkPhysicalDevice> devices(deviceCount);
        vkEnumeratePhysicalDevices(instance, &deviceCount, devices.data());
        VkPhysicalDeviceProperties properties{};
        vkGetPhysicalDeviceProperties(devices[0], &properties);
        info << properties.deviceName;
    }
    vkDestroyInstance(instance, nullptr);
    info << ". RIFE JNI загружен; inference ещё не проверен.";
    return env->NewStringUTF(info.str().c_str());
}

static bool bitmap_to_rgb(JNIEnv* env, jobject bitmap, ncnn::Mat& image) {
    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width == 0 || info.height == 0) return false;
    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels) return false;
    image.create(static_cast<int>(info.width), static_cast<int>(info.height), (size_t)3u, 3);
    if (image.empty()) { AndroidBitmap_unlockPixels(env, bitmap); return false; }
    for (uint32_t y = 0; y < info.height; ++y) {
        const uint8_t* src = static_cast<const uint8_t*>(pixels) + y * info.stride;
        uint8_t* dst = image.row<uint8_t>(static_cast<int>(y));
        for (uint32_t x = 0; x < info.width; ++x) {
            dst[x * 3] = src[x * 4]; dst[x * 3 + 1] = src[x * 4 + 1]; dst[x * 3 + 2] = src[x * 4 + 2];
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    return true;
}

static bool rgb_to_bitmap(JNIEnv* env, const ncnn::Mat& image, jobject bitmap) {
    AndroidBitmapInfo info{};
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        info.width != static_cast<uint32_t>(image.w) || info.height != static_cast<uint32_t>(image.h)) return false;
    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels) return false;
    for (int y = 0; y < image.h; ++y) {
        const uint8_t* src = image.row<const uint8_t>(y);
        uint8_t* dst = static_cast<uint8_t*>(pixels) + y * info.stride;
        for (int x = 0; x < image.w; ++x) {
            dst[x * 4] = src[x * 3]; dst[x * 4 + 1] = src[x * 3 + 1];
            dst[x * 4 + 2] = src[x * 3 + 2]; dst[x * 4 + 3] = 255;
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    return true;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_astra_lirarife_NativeRife_nativeInterpolateMidpoint(
        JNIEnv* env, jobject /* thiz */, jobject startBitmap, jobject endBitmap,
        jobject outputBitmap, jstring modelDirectory) {
    LOGI("midpoint: entered JNI");
    if (!startBitmap || !endBitmap || !outputBitmap || !modelDirectory) return -100;
    ncnn::Mat input0, input1;
    if (!bitmap_to_rgb(env, startBitmap, input0) || !bitmap_to_rgb(env, endBitmap, input1)) return -101;
    if (input0.w != input1.w || input0.h != input1.h) return -102;
    LOGI("midpoint: input converted %dx%d", input0.w, input0.h);

    AndroidBitmapInfo outInfo{};
    if (AndroidBitmap_getInfo(env, outputBitmap, &outInfo) != ANDROID_BITMAP_RESULT_SUCCESS ||
        outInfo.width != static_cast<uint32_t>(input0.w) || outInfo.height != static_cast<uint32_t>(input0.h) ||
        outInfo.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return -103;

    const char* modelChars = env->GetStringUTFChars(modelDirectory, nullptr);
    if (!modelChars) return -104;
    const std::string modelDir(modelChars);
    env->ReleaseStringUTFChars(modelDirectory, modelChars);
    const std::string paramPath = modelDir + "/flownet.param", binPath = modelDir + "/flownet.bin";
    if (access(paramPath.c_str(), R_OK) != 0 || access(binPath.c_str(), R_OK) != 0) {
        LOGE("model missing/unreadable: %s | %s", paramPath.c_str(), binPath.c_str()); return -110;
    }

    LOGI("midpoint: creating NCNN GPU instance");
    ncnn::create_gpu_instance();
    const int gpuCount = ncnn::get_gpu_count();
    LOGI("midpoint: NCNN GPU count=%d", gpuCount);
    if (gpuCount <= 0) { ncnn::destroy_gpu_instance(); return -105; }

    int result = -106;
    {
        LOGI("midpoint: constructing RIFE v4");
        RIFE rife(0, false, false, false, 1, false, true);
        LOGI("midpoint: loading model from %s (FP16 disabled build)", modelDir.c_str());
        const int loadResult = rife.load(modelDir);
        LOGI("midpoint: model load returned %d", loadResult);
        if (loadResult != 0) {
            LOGE("RIFE model load failed: %d", loadResult); result = -107;
        } else {
            ncnn::Mat output;
            LOGI("midpoint: entering rife.process timestep=0.5");
            result = rife.process(input0, input1, 0.5f, output);
            LOGI("midpoint: rife.process returned %d, output=%dx%d", result, output.w, output.h);
            if (result == 0 && !rgb_to_bitmap(env, output, outputBitmap)) result = -108;
            if (result != 0) LOGE("RIFE process failed: %d", result);
        }
    }
    LOGI("midpoint: destroying NCNN GPU instance");
    ncnn::destroy_gpu_instance();
    LOGI("midpoint: finished result=%d", result);
    return result;
}

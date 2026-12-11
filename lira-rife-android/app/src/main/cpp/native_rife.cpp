#include <jni.h>
#include <vulkan/vulkan.h>
#include <string>
#include <sstream>

extern "C" JNIEXPORT jstring JNICALL
Java_com_astra_lirarife_NativeRife_nativeBackendInfo(JNIEnv* env, jobject /* thiz */) {
    // Use Vulkan 1.0 directly: vkEnumerateInstanceVersion is not exported by some Android API 24 loaders.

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
        VkPhysicalDevice device = VK_NULL_HANDLE;
        vkEnumeratePhysicalDevices(instance, &deviceCount, &device);
        VkPhysicalDeviceProperties properties{};
        vkGetPhysicalDeviceProperties(device, &properties);
        info << properties.deviceName;
    }
    vkDestroyInstance(instance, nullptr);
    info << ". RIFE inference ещё не подключён.";
    return env->NewStringUTF(info.str().c_str());
}

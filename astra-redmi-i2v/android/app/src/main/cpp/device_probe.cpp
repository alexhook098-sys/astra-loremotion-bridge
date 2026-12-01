#include <jni.h>
#include <string>
#include <sstream>
#include <dlfcn.h>
#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <android/NeuralNetworks.h>

using GetPlatformIDs = int (*)(unsigned int, void*, unsigned int*);
using GetPlatformInfo = int (*)(void*, unsigned int, size_t, void*, size_t*);
using GetDeviceIDs = int (*)(void*, unsigned long, unsigned int, void**, unsigned int*);
using GetDeviceInfo = int (*)(void*, unsigned int, size_t, void*, size_t*);

static std::string eglProbe() {
    std::ostringstream out;
    EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLint major = 0, minor = 0;
    if (display == EGL_NO_DISPLAY || !eglInitialize(display, &major, &minor)) {
        out << "EGL: unavailable (" << eglGetError() << ")\n";
        return out.str();
    }
    const EGLint attrs[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE,
                            EGL_OPENGL_ES2_BIT, EGL_NONE};
    EGLConfig config; EGLint count = 0;
    if (!eglChooseConfig(display, attrs, &config, 1, &count) || count == 0) {
        out << "EGL: initialized, no ES2 pbuffer config\n";
        eglTerminate(display); return out.str();
    }
    const EGLint pAttrs[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
    EGLSurface surface = eglCreatePbufferSurface(display, config, pAttrs);
    const EGLint cAttrs[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
    EGLContext context = eglCreateContext(display, config, EGL_NO_CONTEXT, cAttrs);
    if (surface != EGL_NO_SURFACE && context != EGL_NO_CONTEXT &&
        eglMakeCurrent(display, surface, surface, context)) {
        const char* renderer = (const char*) glGetString(GL_RENDERER);
        const char* version = (const char*) glGetString(GL_VERSION);
        out << "EGL: " << major << "." << minor << "\n";
        out << "GL_RENDERER: " << (renderer ? renderer : "unknown") << "\n";
        out << "GL_VERSION: " << (version ? version : "unknown") << "\n";
    } else out << "EGL: context creation failed (" << eglGetError() << ")\n";
    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context);
    if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface);
    eglTerminate(display);
    return out.str();
}

static std::string openclProbe() {
    std::ostringstream out;
    void* lib = dlopen("libOpenCL.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) lib = dlopen("libOpenCL.so.1", RTLD_NOW | RTLD_LOCAL);
    if (!lib) return "OpenCL: libOpenCL not loadable\n";
    auto getPlatforms = (GetPlatformIDs)dlsym(lib, "clGetPlatformIDs");
    auto getPlatformInfo = (GetPlatformInfo)dlsym(lib, "clGetPlatformInfo");
    auto getDevices = (GetDeviceIDs)dlsym(lib, "clGetDeviceIDs");
    auto getDeviceInfo = (GetDeviceInfo)dlsym(lib, "clGetDeviceInfo");
    if (!getPlatforms || !getPlatformInfo || !getDevices || !getDeviceInfo) {
        out << "OpenCL: library found, required symbols missing\n";
        dlclose(lib); return out.str();
    }
    unsigned int n = 0;
    int rc = getPlatforms(0, nullptr, &n);
    out << "OpenCL platform query: " << rc << ", count=" << n << "\n";
    if (rc == 0 && n) {
        void* platforms[16] = {};
        unsigned int take = n > 16 ? 16 : n;
        getPlatforms(take, platforms, nullptr);
        for (unsigned int i=0; i<take; ++i) {
            char name[256] = {};
            getPlatformInfo(platforms[i], 0x0902, sizeof(name)-1, name, nullptr);
            out << "Platform[" << i << "]: " << name << "\n";
            unsigned int dn = 0;
            int drc = getDevices(platforms[i], 0xFFFFFFFFUL, 0, nullptr, &dn);
            out << "  device query: " << drc << ", count=" << dn << "\n";
            if (drc == 0 && dn) {
                void* devices[16] = {};
                unsigned int dt = dn > 16 ? 16 : dn;
                getDevices(platforms[i], 0xFFFFFFFFUL, dt, devices, nullptr);
                for (unsigned int j=0; j<dt; ++j) {
                    char deviceName[256] = {};
                    char version[256] = {};
                    getDeviceInfo(devices[j], 0x102B, sizeof(deviceName)-1, deviceName, nullptr);
                    getDeviceInfo(devices[j], 0x102F, sizeof(version)-1, version, nullptr);
                    out << "  Device[" << j << "]: " << deviceName << " | " << version << "\n";
                }
            }
        }
    }
    dlclose(lib);
    return out.str();
}

static std::string nnapiProbe() {
    std::ostringstream out;
    uint32_t count = 0;
    int rc = ANeuralNetworks_getDeviceCount(&count);
    out << "NNAPI device query: " << rc << ", count=" << count << "\n";
    for (uint32_t i=0; rc == 0 && i<count && i<32; ++i) {
        ANeuralNetworksDevice* device = nullptr;
        if (ANeuralNetworks_getDevice(i, &device) != ANEURALNETWORKS_NO_ERROR || !device) continue;
        const char *name = nullptr, *version = nullptr;
        int32_t type = -1;
        ANeuralNetworksDevice_getName(device, &name);
        ANeuralNetworksDevice_getVersion(device, &version);
        ANeuralNetworksDevice_getType(device, &type);
        out << "  [" << i << "] " << (name ? name : "?")
            << " | version=" << (version ? version : "?") << " | type=" << type << "\n";
    }
    return out.str();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_astra_redmii2v_MainActivity_nativeProbe(JNIEnv* env, jobject) {
    std::ostringstream out;
    out << "=== EGL / OpenGL ES ===\n" << eglProbe();
    out << "\n=== OpenCL ===\n" << openclProbe();
    out << "\n=== NNAPI ===\n" << nnapiProbe();
    return env->NewStringUTF(out.str().c_str());
}


// NNAPI-only probe entry point. It intentionally avoids EGL and OpenCL.
extern "C" JNIEXPORT jstring JNICALL
Java_com_astra_redmii2v_NnapiProbeActivity_nativeNnapiProbe(JNIEnv* env, jobject) {
    std::ostringstream out;
    out << "=== NNAPI DEVICE INVENTORY (isolated process) ===\\n";
    uint32_t count = 0;
    int rc = ANeuralNetworks_getDeviceCount(&count);
    out << "NNAPI device query: " << rc << ", count=" << count << "\\n";
    for (uint32_t i = 0; rc == ANEURALNETWORKS_NO_ERROR && i < count && i < 32; ++i) {
        ANeuralNetworksDevice* device = nullptr;
        int grc = ANeuralNetworks_getDevice(i, &device);
        if (grc != ANEURALNETWORKS_NO_ERROR || !device) {
            out << "  [" << i << "] getDevice error=" << grc << "\\n";
            continue;
        }
        const char *name = nullptr, *version = nullptr;
        int32_t type = -1;
        int nrc = ANeuralNetworksDevice_getName(device, &name);
        int vrc = ANeuralNetworksDevice_getVersion(device, &version);
        int trc = ANeuralNetworksDevice_getType(device, &type);
        out << "  [" << i << "] name=" << (nrc == 0 && name ? name : "?")
            << " | version=" << (vrc == 0 && version ? version : "?")
            << " | type=" << (trc == 0 ? type : -1) << "\\n";
    }
    out << "NOTE: enumeration only; no model execution or acceleration is proven.\\n";
    return env->NewStringUTF(out.str().c_str());
}

# ASTRA V2 RealSR JNI integration

Status: implementation branch preparation; no JNI runtime is claimed yet.

## Why the CLI path is abandoned

The diagnostic ZIP was extracted correctly into the app-private directory. Android then rejected direct execution of `realsr-ncnn` with `EACCES / Permission denied`. Do not attempt to work around this by moving the executable to shared storage or weakening Android security. The Android app must call a native library loaded by the runtime.

## Verified device and existing package

- Target device: Samsung Galaxy A12, Android 13, arm64-v8a, Exynos 850, Mali-G52.
- RealSR-NCNN CLI x2 and x4 inference was previously run successfully from Termux with Vulkan GPU id 0.
- Existing package contains the CLI, `libncnn.so`, and x2/x4 param/bin files. It does not contain the NCNN C++ headers or a reproducible NCNN source/build manifest.
- Existing `libncnn.so` is not sufficient to compile a JNI wrapper against NCNN APIs.

## Upstream source inspection

Inspected `tumuyan/RealSR-NCNN-Android`, directory `RealSR-NCNN-Android-CLI/RealSR/src/main/jni`.

Relevant upstream files:
- `realsr.h`: `RealSR(int gpuid, bool tta_mode, int num_threads)`, `load(parampath, modelpath)`, `process(ncnn::Mat, ncnn::Mat)`, `process_cpu(...)`.
- `realsr.cpp`: RealSR implementation and Vulkan compute shader integration.
- `realsr_preproc.comp.hex.h`, `realsr_preproc_tta.comp.hex.h`, `realsr_postproc.comp.hex.h`, `realsr_postproc_tta.comp.hex.h`: embedded shader bytecode headers.
- Upstream CLI CMake links NCNN, OpenCV and WebP because `main.cpp` owns file decoding/encoding. ASTRA should avoid importing the CLI and its file-I/O dependencies; Android Bitmap decode/encode can supply pixels to the RealSR core.

The inspected upstream JNI directory CMakeLists builds an executable from `main.cpp` and `realsr.cpp`; it is not itself a JNI implementation. Do not copy that CMakeLists unchanged.

## Intended ASTRA architecture

1. Build NCNN for Android `arm64-v8a` with Vulkan enabled and shared-library mode, from a pinned source revision. Package its matching runtime library and headers as build inputs.
2. Compile upstream RealSR core (`realsr.cpp`, `realsr.h`, four shader headers) into an ASTRA-owned JNI shared library.
3. Expose a narrow JNI API:
   - initialize a RealSR instance with GPU id, model param/bin paths, scale and tile size;
   - process an Android Bitmap or direct pixel buffer;
   - return a newly allocated output Bitmap / pixel buffer;
   - release native resources deterministically.
4. Kotlin performs work off the main thread, decodes the chosen image, invokes JNI, and saves a separate output copy. Never overwrite the source.
5. Validate on the actual Galaxy A12: JNI load, Vulkan device selection, x2 inference, x4 inference, output dimensions, memory pressure, cancellation/error handling.
6. Only after device validation, add the «Улучшить» action to image cards. Video, RIFE and animation are explicitly out of scope.

## Build gates

- [ ] Pin exact NCNN source commit and record license/version.
- [ ] Pin exact RealSR upstream commit and preserve its license notices.
- [ ] Verify model provenance and redistribution terms before bundling model weights.
- [ ] Add Android CMake/NDK configuration for the app module and CI.
- [ ] Build arm64 JNI library and load it from Kotlin.
- [ ] Run inference on the target phone and compare x2/x4 output to the already verified Termux baseline.
- [ ] Add UI only after inference succeeds.

## Safety / scope

This branch is isolated from the working Bing V2 branch. Do not change Bing, browser automation, chat rendering, or existing generation flows. The diagnostic Activity may remain temporarily for package inspection, but it is not the final upscaler UI. No successful JNI build or on-device inference is claimed until the corresponding CI and device tests pass.


## Pinned RealSR source imported into ASTRA

The upstream RealSR implementation is now vendored under `app-v2/src/main/cpp/realsr_upstream/` from the immutable upstream commit:

- Repository: `tumuyan/RealSR-NCNN-Android`
- Release: `1.13.2`
- Commit: `0eb16763761e46f55c6223439ca1ad20216bc4ab`
- `realsr.cpp` blob: `19b0cfa7ca31d9aa0ed7719641c14428e06c23aa`
- `realsr.h` blob: `0d7873a1a8215ed4e28ae15fc5f8afacfb7c7a7b`
- Shader headers are imported alongside the core: `realsr_preproc.comp.hex.h`, `realsr_postproc.comp.hex.h`, `realsr_preproc_tta.comp.hex.h`, `realsr_postproc_tta.comp.hex.h`.
- Upstream LICENSE notices copied to `realsr_upstream/LICENSE`. The file contains MIT notices for tumuyan and the incorporated nihui RealSR-NCNN-Vulkan code.

This is source vendoring only. It does not yet compile or execute in ASTRA.

## NCNN dependency decision still open

The upstream project documents NCNN as a separate Android Vulkan shared package and its CMake links an imported NCNN library with the matching headers. ASTRA's Termux `libncnn.so` archive does not include those headers or a matching reproducible build manifest. Do not link that library against arbitrary headers or a different NCNN revision.

Next engineering action: pin one NCNN source/release revision and build it in CI for Android `arm64-v8a` with Vulkan enabled and shared-library output. Then link the vendored RealSR core into `libastra_realsr.so` through an ASTRA-owned JNI adapter. The upstream CLI CMake must not be copied unchanged: it builds an executable and also pulls OpenCV/WebP for CLI image I/O.

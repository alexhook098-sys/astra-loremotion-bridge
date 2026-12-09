# ASTRA V2 — Real-ESRGAN integration plan

## Goal
Add an offline, on-device super-resolution tool to Pillow Studio. It must be a separate action from Pillow filters and must never silently replace the original image.

## Runtime architecture
- Kotlin UI owns model state, file selection, progress, cancellation, and result persistence.
- A JNI wrapper calls an Android NDK build of ncnn / Real-ESRGAN.
- Model weights are downloaded on demand into app-private storage, not embedded in the APK.
- The downloader verifies HTTPS response, expected byte length, and a pinned SHA-256 manifest before activating a model.
- Tiled inference is required to bound RAM use on mid-range phones. Tile size and Vulkan/CPU mode must be configurable.
- Vulkan is an optional acceleration path; CPU fallback must remain available. Device support is detected at runtime rather than inferred from the GPU name.
- The first supported photo model is the general-purpose RealESRGAN x4plus. Anime models are a later selectable profile.
- Export writes a new file, preserves the source, reports input/output dimensions and elapsed time, and supports cancellation between tiles.

## Device constraints
The APK targets arm64-v8a and armeabi-v7a. Native libraries must be built and tested for both ABIs. Model loading and inference run off the UI thread. Large images must be tiled; memory use and thermal behavior must be measured on real devices before enabling Vulkan by default.

## Licensing and distribution gate
- The upstream Real-ESRGAN repository identifies its source license as BSD-3-Clause: https://github.com/xinntao/Real-ESRGAN
- The upstream Real-ESRGAN-ncnn-vulkan implementation identifies its license as MIT: https://github.com/xinntao/Real-ESRGAN-ncnn-vulkan
- Keep the required copyright and license notices in the app's third-party notices.
- Before redistributing any pretrained model weights inside ASTRA or serving them from an ASTRA-controlled mirror, verify the exact release asset's terms and provenance. Until that review is complete, do not bundle model weights in the APK or advertise commercial clearance for the weights.
- The feature can be commercially offered only after the exact code, native dependencies, model weights, and distribution method have each passed license review.

## Acceptance tests
1. Model download resumes or restarts safely and rejects a bad checksum.
2. First run explains the model download size and storage requirement.
3. A sample photo completes x4 inference without blocking chat or crashing.
4. A low-memory image completes using tiles or reports a clear recoverable error.
5. CPU fallback works when Vulkan is unavailable.
6. Output dimensions, preview, save/share, and source preservation are verified on physical Android devices.
7. Compare output quality and runtime on both a portrait photo and a detailed landscape photo.

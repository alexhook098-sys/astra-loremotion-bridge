# ASTRA V2 — Local Real-ESRGAN integration

Status: integration preparation. No inference engine or model weights are bundled yet.

## Current app constraints
- Android application module: `app-v2`.
- ABI filter: `arm64-v8a`.
- minSdk 26, compileSdk 35, Java/Kotlin 17.
- Existing media card entry point: `MainActivity.addMediaCard(...)`.
- Existing image helper `pillow_tools.py` is conventional Pillow processing, not neural super-resolution.
- Existing video processing uses FFmpegKit.

## Intended architecture
1. Kotlin UI adds an explicit "AI upscale ×4" action only for image cards.
2. The action copies the selected ContentResolver URI into app-private working storage; it never modifies the source URI or original media.
3. Native JNI adapter owns image decode, tiled inference, tile overlap/blending, output encode, cancellation, and error reporting.
4. ncnn is the inference runtime. Vulkan is an optional backend; CPU remains the required fallback.
5. Model files are installed as verified assets (exact filenames, byte lengths, SHA-256) and loaded from app-private storage. Do not ship placeholder model files.
6. Output is a new JPEG/PNG in ASTRA's private media output directory, then registered through the existing save/copy flow.
7. Video support is a separate phase: frame extraction, AnimeVideo-v3 inference, muxing with original audio and frame rate.

## Candidate model identifiers
- Photo: `realesrgan-x4plus`
- Anime/illustration: `realesrgan-x4plus-anime` (verify the exact upstream model naming and files before packaging)
- Video: `realesr-animevideov3` variants; do not enable until per-frame pipeline and temporal consistency are validated.

## Device-safety requirements
- Detect Vulkan availability at runtime; never assume the Mali/Exynos GPU path works.
- Start with CPU inference and conservative tile sizes; benchmark before choosing defaults.
- Avoid decoding full-resolution source and 4x output simultaneously when memory pressure is high.
- Fail gracefully on OOM; preserve source and clean partial output.
- Do not run inference on the Android main thread.
- Report backend, dimensions, elapsed time, and any fallback in diagnostics.

## Licensing and provenance
- Keep the upstream ncnn and Real-ESRGAN license notices with the app distribution.
- Verify the license/provenance of each downloaded model weight independently; do not infer model-weight licensing solely from repository source-code licensing.
- Pin all native SDK/model versions and verify SHA-256 before accepting downloaded assets.

## Acceptance criteria
- Image card action creates a separate output and leaves original bytes unchanged.
- Both photo and anime model paths load real, non-placeholder weights.
- CPU path succeeds on arm64; Vulkan is used only after successful runtime/device initialization and inference.
- Large inputs are tiled and do not crash the app under constrained memory.
- Build and install on Galaxy A12 / Android 13; record actual timing and peak memory.
- Only after image acceptance, begin the video phase.

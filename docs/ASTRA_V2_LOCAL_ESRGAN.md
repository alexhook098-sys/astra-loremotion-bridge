# ASTRA V2 — Local image upscaler (RealSR / ESRGAN investigation)

Status: Termux engine package received and structurally verified; app integration is not yet implemented. No engine or model weights are bundled in the APK.

## Scope agreed for the first phase
- Image upscaling only.
- A future "Улучшить" action belongs directly on an image card in chat.
- Never overwrite the original image. Produce a separate enhanced copy.
- No video processing, RIFE, animation, or frame interpolation in this phase.
- Keep this work isolated from the working Bing V2 branch.

## Current app constraints
- Android application module: `app-v2`.
- ABI filter: `arm64-v8a`.
- minSdk 26, compileSdk 35, Java/Kotlin 17.
- Existing media card entry point: `MainActivity.addMediaCard(...)`.
- Existing image helper `pillow_tools.py` is conventional Pillow processing, not neural super-resolution.
- Existing video processing uses FFmpegKit; it is out of scope for this phase.

## Termux package received and verified
User supplied `astra_esrgan_package.zip`, assembled from the Termux environment on the Galaxy A12.

Archive facts:
- SHA-256 (updated archive including NCNN runtime): `a83fc7a27d149230972e310c664b10b353945edd469686bda63aa9dff3ef4a70`
- ZIP integrity test passed.
- Archive size: 8,903,162 bytes; ZIP integrity test passed and the SHA-256 matches the user's Termux output.
- Archive contains an Android AArch64 ELF executable `realsr-ncnn`, its required `libncnn.so`, and two model directories:
  - `models/models-Real-x2/x2.param` + `x2.bin`
  - `models/models-Real-x4/x4.param` + `x4.bin`
- Executable identifies Android linker `/system/bin/linker64`, minimum Android API 24+, NDK r25c.
- `libncnn.so`: 9,968,704 bytes, ELF64 AArch64, Android API 21+, NDK r29, SONAME `libncnn.so`; SHA-256 `17f3c033ef4837262919e179f26c4ef439dbb4a452d595a12086cbdf953310fb`.
- Engine `DT_NEEDED` includes `libncnn.so`; Termux `ldd` resolved it from `/data/data/com.termux/files/home/libncnn.so`. The NCNN library itself depends only on Android system libraries (`libdl`, `libandroid`, `libjnigraphics`, `liblog`, `libm`, `libc`). `libc++` resolves to the Android system library on the tested device.
- The archive now contains the runtime library; this does not yet prove app-private loading or Vulkan access from ASTRA.
- Package test note identifies the GPU as Mali-G52.

Verified Termux runtime observations (single sample image; not a performance guarantee):
- GPU mode `-g 0` initialized successfully and completed x2 and x4 processing.
- x2 output: 1440×3200 PNG, approximately 1.4 MB, reported total time 82.976 s.
- x4 output: 2880×6400 PNG, approximately 5.9 MB, reported total time 85.088 s.
- Tested tile size: 64.
- CPU mode `-g -1` crashed with a segmentation fault after engine initialization. CPU fallback is therefore NOT supported by current evidence.
- Image quality has not yet been visually evaluated against the source; dimensions and file output were verified.

The archive was inspected in the development environment:
- ZIP entries and checksum match the supplied package.
- Model parameter headers differ between x2 and x4 and were readable.
- The Android executable cannot be run in the Linux development runtime, so Termux is the only confirmed runtime environment so far.

## Upstream source identified
The executable's embedded build path (`RealSR-NCNN-Android`) matches the upstream project `tumuyan/RealSR-NCNN-Android`. Its README describes a CLI project specifically intended to build Android console programs for Termux, and its RealSR module supports RealSR and Real-ESRGAN-format ncnn models. The repository LICENSE contains MIT notices for the author's code and incorporated `realsr-ncnn-vulkan` code. The exact source revision used to build the supplied executable is still unknown; do not assume the current upstream revision matches the binary. The repository README separately acknowledges model sources, so the engine license does not settle the weights' licenses. See upstream README and LICENSE before redistribution.

## Important integration limitation
The received executable is a command-line Android binary, not a JNI library. A successful Termux run does not prove that it can be launched from ASTRA's app sandbox. Before app integration, verify:
1. Verify that the bundled `libncnn.so` loads from ASTRA's app-private directory and is compatible with the executable at runtime.
2. Whether Android permits execution from the app-private directory on supported devices.
3. Whether the executable can access Vulkan from the app process and initialize Mali-G52 reliably.
4. Cancellation, process cleanup, output handling, and memory behavior under Android app lifecycle constraints.

Do not simply copy the executable into the APK and declare the feature integrated. Prefer a supported native/JNI integration or a carefully isolated app-private process adapter only after the sandbox launch test succeeds. Do not silently fall back to CPU: the tested CPU path currently crashes.

## V2 source audit (current branch)

Inspected the actual `app-v2` source on this branch:
- The app already has a dedicated `Pillow Studio` panel in `MainActivity.kt` and a background single-thread `worker` executor. Pillow processing copies the selected `ContentResolver` URI into cache and writes a separate output under `filesDir/pillow-studio`.
- `addMediaCard(...)` currently creates a generic action row with Share / Save copy / Remove. The card supports both image and video types; a future upscale action must be added only when `type != "video"`.
- The current app module is `app-v2`, package `com.astra.publicapp`, minSdk 26, arm64-v8a only, Kotlin/Java 17, Chaquopy Python 3.11. It already uses `jniLibs` packaging configuration, but no NCNN/JNI integration exists.
- `realsr-ncnn` is a CLI executable rather than a JNI library. The supplied executable and NCNN library have not yet been launched from the app process. No APK or on-device app-sandbox test has been completed.

## Next implementation gate

Before adding the visible upscale action, add a small isolated diagnostic flow that imports the user-supplied ZIP into app-private storage, validates the expected files, and attempts a harmless `realsr-ncnn -h` launch with the bundled `libncnn.so` available in the same private runtime directory. Record exit code/stdout/stderr and whether Vulkan is enumerated. If Android blocks execution or the CLI cannot initialize Vulkan in the app process, stop this approach and port the upstream processing engine into a properly built JNI shared library instead. Do not add the full model payload to the APK or repository until source and model licensing/provenance are verified.

## App-private diagnostic implementation

Added an isolated diagnostic screen, reachable from Laboratory → "RealSR · диагностика":
- The user selects the previously supplied ZIP through Android's document picker.
- The ZIP is extracted into `filesDir/realsr-diagnostic`; it is not embedded in the APK or committed to the repository.
- Extraction rejects absolute/traversal paths and caps compressed archive size at 80 MiB and expanded payload at 120 MiB.
- The diagnostic validates the CLI, `libncnn.so`, and all x2/x4 model files, then marks the CLI executable.
- A separate opt-in action runs only `realsr-ncnn -h` with the private directory as working directory and `LD_LIBRARY_PATH`.
- The screen records exit code, stdout/stderr, timeout/failure and Android's Vulkan feature declarations.
- This help probe does NOT initialize Vulkan or perform inference. A successful result proves only that the CLI can start from app-private storage and load enough runtime to print help.
- No native executable, NCNN shared library, or model weights are packaged into the APK at this stage.

Implementation files:
- `app-v2/src/main/java/com/astra/publicapp/RealSrDiagnosticActivity.kt`
- `app-v2/src/main/AndroidManifest.xml`
- `app-v2/src/main/java/com/astra/publicapp/MainActivity.kt` (Laboratory entry point)

The diagnostic is not yet build-verified or device-tested. The next gate is to build the feature branch, install the APK on Galaxy A12, select the ZIP from Download, and capture the complete diagnostic output. Only after the help probe passes should a separate Vulkan initialization/inference probe be designed.

## Intended ASTRA architecture
1. Kotlin UI adds an explicit upscale action only for image cards.
2. The action copies the selected ContentResolver URI into app-private working storage; it never modifies the source URI or original media.
3. A background worker invokes the verified engine only after app-sandbox execution has been proven.
4. Model assets are installed as verified assets with exact filenames, byte lengths, and SHA-256 checks.
5. Output is a new PNG/JPEG, then registered through ASTRA's existing media save/copy flow.
6. Report a clear error if Vulkan initialization or inference fails; preserve the original and remove partial output.

## Candidate model and engine notes
- The received x2/x4 weights are the exact files from the supplied Termux package. Their upstream names, architecture provenance, training dataset, and redistribution license have not yet been independently established.
- Do not relabel these files as official Real-ESRGAN x4plus or anime models without evidence.
- Photo and illustration model selection can be designed later, after the current x2/x4 weights are identified and visually tested.
- Do not add video models in this phase.

## Device-safety requirements
- Treat GPU/Vulkan as the only currently demonstrated backend for this package.
- Probe Vulkan and the required device at runtime; never assume every Android GPU is compatible.
- Start with conservative tiling (64 was tested in Termux only); validate tile sizes and memory use inside ASTRA.
- Avoid decoding full-resolution source and full-resolution output simultaneously when memory pressure is high.
- Fail gracefully on OOM or GPU initialization failure; preserve source and clean partial output.
- Do not run inference on the Android main thread.
- Report backend, dimensions, elapsed time, and failure details in diagnostics.

## Licensing and provenance
- The package does not currently include a source LICENSE or model provenance/license files. The bundled NCNN shared library's exact source revision/build provenance also remains to be pinned and its required notices verified.
- Source project identified as `tumuyan/RealSR-NCNN-Android`; the exact source revision used to build this binary is still not identified. Verify the pinned source and incorporated dependency notices before redistributing the executable.
- Verify the license/provenance of each model weight independently; do not infer model-weight licensing from the engine's source-code license.
- Preserve all required upstream notices and pin source/model versions before distribution.
- Do not package or publish the received binary/model files in the app until these checks are complete.

## Acceptance criteria
- Identify and document the engine source/revision and model weight provenance/licenses.
- Prove the executable can run from ASTRA's app-private sandbox on the target Android version, or replace it with a properly built native/JNI integration.
- Demonstrate successful GPU inference from inside ASTRA on Galaxy A12 / Android 13.
- Image card action creates a separate output and leaves original bytes unchanged.
- x2 and x4 outputs are visually inspected for quality and artifacts.
- Large inputs are tiled and do not crash the app under constrained memory.
- Record actual app-process timing, memory use, backend, and errors.
- Only after image acceptance, consider additional image models. Video remains a separate future phase.

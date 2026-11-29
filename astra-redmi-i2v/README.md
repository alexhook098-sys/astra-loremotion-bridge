# ASTRA REDMI I2V ENGINE

Independent Android I2V project for the Redmi Note 7 target (Snapdragon 660 / Adreno 512 / 4 GB RAM / Android 10 / arm64-v8a).

## Non-negotiable requirement
The final renderer must synthesize temporally new image content with a trained neural I2V model. Optical flow, frame interpolation, camera transforms, and prompt-only image generation are not accepted as the primary generator.

## Current engineering status
- [x] Isolated development branch and standalone Android project scaffold.
- [x] Android 10-compatible image picker and prompt UI.
- [x] CI workflow builds a debug APK and runs static checks.
- [ ] Select and validate a real I2V checkpoint and its exact tensor contract.
- [ ] Export/convert model components for Android ARM64.
- [ ] Implement native inference backend and bounded-memory execution.
- [ ] Verify generated frames on Snapdragon 660 device.
- [ ] Export neural frames to MP4.

The current app intentionally reports that the model runtime is not installed. It does not create fake video.

## Candidate model investigation
The first candidate is HUST MobileI2V (270M denoiser, distilled two-step sampler). It is a genuine I2V model with public inference code and checkpoint. However, the published mobile speed claim is not proof of support for Snapdragon 660, and its reference pipeline also uses separate video VAE / text encoder assets. The model must pass graph, memory, operator, and device tests before being selected for release.

## Build
Open `android/` in Android Studio or run:
```sh
gradle -p android assembleDebug
```
APK output: `android/app/build/outputs/apk/debug/app-debug.apk`

## Device target
- minSdk 29 (Android 10)
- ABI: arm64-v8a
- Snapdragon 660 / Adreno 512
- 4 GB RAM

## Architecture principles
1. Model manifest records source, license, hashes, tensor names/shapes/dtypes, and required components.
2. Model files are downloaded individually and verified before loading.
3. Inference is sequential: text/image encode -> denoiser -> decoder; release each stage's session/buffers when possible.
4. GPU backend is capability-probed. Unsupported operators fall back explicitly to CPU; no silent backend claim.
5. Generation is cancellable and memory-budgeted.
6. Export is a separate muxing stage; MP4 encoding is not treated as generation.

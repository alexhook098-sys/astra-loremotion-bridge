# ASTRA V2 RealSR native dependency pins

This file records the native dependency pairing used by the RealSR JNI integration.
Do not replace either pin independently without rebuilding and testing the JNI adapter.

## RealSR

- Repository: https://github.com/tumuyan/RealSR-NCNN-Android
- Release: 1.13.2
- Commit: `0eb16763761e46f55c6223439ca1ad20216bc4ab`
- Vendored source: `app-v2/src/main/cpp/realsr_upstream/`
- Upstream license: MIT (see vendored LICENSE).

## NCNN

- Repository: https://github.com/Tencent/ncnn
- Tag: `20260113`
- Commit: `e956fbf9bd97fe945df35d736747dc816f8b5f42`
- Upstream RealSR setup script pins this exact NCNN tag (`3rdparty/setup.sh`).
- Android Vulkan shared archive:
  `ncnn-20260113-android-vulkan-shared.zip`
- Asset URL:
  https://github.com/Tencent/ncnn/releases/download/20260113/ncnn-20260113-android-vulkan-shared.zip
- SHA-256: `b9ec10f8ad5952a5b808abeb60b2580736ea3b937817749df5e66118d67c6848`
- GitHub release asset ID: `339765996`
- Target ABI for ASTRA: `arm64-v8a`

## Why this exact pairing

The upstream RealSR repository's own `3rdparty/setup.sh` pins NCNN 20260113.
Using that version avoids guessing compatibility from a newer NCNN release.
The official NCNN Android Vulkan shared archive supplies the ABI-specific headers
and shared library as a matched pair. Do not use the previously tested Termux
`libncnn.so`: its build provenance and headers do not match this dependency pin.

## Integration constraints

- Build a JNI shared library; never execute the standalone RealSR CLI from app-private storage.
- Link against the pinned NCNN Android Vulkan shared library and package its runtime dependency.
- Use Android Bitmap pixel buffers for image I/O; CLI-only OpenCV/WebP file handling is not required.
- Keep model weights user-supplied until their redistribution/commercial license is verified.
- The upstream RealSR C++ source is not itself a JNI adapter. The adapter must own Vulkan
  initialization/cleanup, RealSR lifetime, Bitmap conversion, validation, and error reporting.

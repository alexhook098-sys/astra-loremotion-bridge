# ASTRA Redmi I2V — Device Diagnostic v1

Status: source implementation committed; Android CI build is the next verification gate. No Redmi-device runtime result exists yet.

## Purpose

Collect actual Android 10 / Snapdragon 660 / Adreno 512 device capabilities before choosing an inference backend. This diagnostic does not generate video, install a model, modify system settings, require root, or claim that an accelerator can execute the future model.

## Included probes

- Android Build metadata: manufacturer, model, device, board, hardware, SoC model, Android release/API, supported ABIs.
- ActivityManager total/available RAM and low-memory state.
- Current app PSS and /proc/meminfo summary.
- EGL initialization and a tiny ES2 pbuffer context; records GL renderer/version if context creation succeeds.
- OpenCL runtime loaded dynamically from libOpenCL.so (or .so.1); enumerates platforms and devices, names and versions.
- NNAPI native device enumeration through libneuralnetworks; records device name, version and type.
- Share-sheet export of the plain-text report.

## Important interpretation limits

1. EGL/GL renderer discovery is not proof that TensorFlow Lite GPU delegate supports the required graph.
2. OpenCL library presence and device enumeration are not proof that the relevant operators can execute or that performance beats CPU.
3. NNAPI device enumeration does not prove that the device can compile/run the planned temporal model. A later tiny graph and partition/benchmark test is required.
4. This first diagnostic does not yet include a TFLite GPU delegate, operator partition report, or measured inference benchmark.
5. App PSS is sampled before native probes; it is not a peak-memory measurement.
6. Only arm64-v8a is packaged.

## Build verification checklist

- [ ] GitHub Actions assembles the APK.
- [ ] APK installs and launches on Redmi Note 7 / Android 10.
- [ ] EGL reports actual renderer/version.
- [ ] OpenCL enumeration succeeds or gives a clear loader/query error.
- [ ] NNAPI enumeration returns the device list or a clear error.
- [ ] User shares the text report for backend selection.

## Backend decision gate

Keep CPU as correctness baseline. Test TFLite GPU delegate only after the diagnostic confirms a usable graphics stack; separately verify operator coverage for matmul, normalization, softmax, causal masking and gather/slice. Test NNAPI with a tiny INT8 graph and confirm actual device execution. Do not select Hexagon or Vulkan solely from chipset capability claims.

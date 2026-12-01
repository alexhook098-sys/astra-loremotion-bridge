# ASTRA Redmi I2V — TFLite operator profiler toolchain decision

Date: 2026-12-01
Branch: feature/astra-redmi-i2v-engine

## Goal
Inspect MobileNet V1 1.0 224 quantized operator execution on Redmi Note 7 (Android 10, arm64, Adreno 512), separating CPU execution from GPU delegate partitions as far as the public TFLite profiler exposes.

## Verified official tool behavior
The official TensorFlow Lite `benchmark_model` tool supports:
- `--enable_op_profiling=true`: per-operator timing and run-order report.
- `--use_gpu=true`: request the GPU delegate on Android.
- Android ARM64 native build target: `//tensorflow/lite/tools/benchmark:benchmark_model`.
- The Android benchmark APK is preferred for app-like performance measurements; native shell binary scheduling can differ from a foreground app.
- The benchmark tool must be built with runtime ops compatible with the model.

Official references:
- https://github.com/tensorflow/tensorflow/blob/master/tensorflow/lite/tools/benchmark/README.md
- https://github.com/tensorflow/tensorflow/blob/master/tensorflow/lite/g3doc/performance/measurement.md

## Version decision
Do NOT treat the published nightly Android ARM64 binary as equivalent to the app's TensorFlow Lite 2.14.0 runtime. Nightly is mutable and may use a different runtime revision. It can be used only as a smoke test of the profiling workflow, with version/hash recorded, not as a direct apples-to-apples comparison.

Preferred route: build `benchmark_model` from TensorFlow tag `v2.14.0`, record the resolved commit, Bazel version, NDK version, binary SHA-256, and build flags. If this exact build cannot be made reproducible, stop and report the blocker rather than silently substituting nightly.

## Execution plan
1. Build pinned TensorFlow v2.14.0 Android ARM64 benchmark tool with operator profiling enabled.
2. Verify binary architecture and record hash/version.
3. Run CPU baseline with `--enable_op_profiling=true`.
4. Run GPU delegate with `--use_gpu=true --enable_op_profiling=true`.
5. Save full stdout/stderr and profile report separately.
6. Inspect whether profiler reports individual original operators, opaque delegate nodes, or both.
7. Count visible delegate partitions and CPU fallback ops only where the report exposes them.
8. Compare native-shell results cautiously with the in-app foreground timing (scheduler/process priority differs).

## Interpretation limits
- Per-op profiler rows are not automatically a complete inventory of GPU kernels.
- A delegate partition can appear as one opaque node; it does not expose internal GPU kernels.
- GPU delegate initialization or `--use_gpu=true` does not prove every graph operation executes on GPU.
- If the tool fails to initialize GPU on this Android firmware, retain CPU profiling results and report the GPU failure precisely.
- Never infer operator coverage from timing ratios.

## Existing device baseline
From in-app TFLite 2.14.0 benchmark:
- Model: MobileNet V1 1.0 224 quantized, 4,276,352 bytes.
- CPU average: 77.173 ms.
- GPU delegate average: 26.571 ms.
- Ratio: 2.90x.
- Full output comparison: 1001 elements, max absolute difference 14, mean absolute difference 0.03097, 12 changed elements.
- GPU delegate attached and inference returned.
- Operator coverage not exposed by current Java probe.

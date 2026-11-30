# ASTRA REDMI I2V — Android Runtime / Backend Investigation v1

**Date:** 30 Nov 2026
**Target:** Redmi Note 7, Android 10, Snapdragon 660, Adreno 512, Hexagon 680 DSP
**Status:** source-based feasibility assessment; device runtime not yet probed.

## 1. Evidence from platform documentation

- Qualcomm's Snapdragon 660 product brief lists Adreno 512 with OpenGL ES 3.2, OpenCL 2.0 full, and Vulkan; it lists Hexagon 680 DSP with Hexagon Vector eXtensions and Snapdragon Neural Processing Engine SDK support. This describes silicon/platform capability, not which vendor drivers are present in a particular Redmi firmware.
- Android NNAPI is available from Android 8.1 and Android 10 adds device discovery/assignment. On Android 10, enumerate NNAPI devices and record each device's name, type and driver version. A missing accelerator or CPU-only list means no assumed DSP/GPU NNAPI acceleration.
- NNAPI may execute unsupported or failed partitions on CPU, depending on compilation path. A successful NNAPI session therefore does not prove full accelerator execution.
- TensorFlow Lite GPU delegate supports a restricted operator set. Its documented list includes common conv/pooling/elementwise/fully-connected/softmax/reshape/transpose operators but does not describe a general transformer attention stack. Unsupported operations may split the graph across GPU and CPU; synchronization can make this slower than CPU-only execution.
- TFLite GPU delegate on Android uses OpenCL or OpenGL ES 3.1+ backends. The Snapdragon 660 GPU is theoretically within the API generation, but the actual device driver and delegate compatibility must be tested.
- Qualcomm Hexagon INT8 acceleration has historically been exposed through vendor-specific SDK/delegate stacks. The actual Redmi firmware's NNAPI/Hexagon driver availability and compatible SDK are unknown. Do not assume that a Snapdragon 660 automatically exposes a usable Hexagon delegate.

## 2. Backend candidates — order of investigation

### A. CPU baseline (mandatory)
Use a small deterministic convolution/fully-connected model and a small transformer-like operator test. Record one-thread and multi-thread latency, peak RSS/PSS, output correctness and thermal behavior. CPU baseline is the control group for all acceleration claims.

### B. TFLite GPU delegate (first GPU probe)
Probe delegate creation, OpenCL backend, then OpenGL backend if needed. Record:
- delegate creation success/failure and exact error;
- delegated node count versus CPU nodes;
- delegate warnings and graph partitions;
- FP16 and FP32 latency;
- peak process memory;
- correctness versus CPU reference.

Do not infer that the whole transformer runs on GPU from successful delegate creation. Build a small operator-coverage graph that includes the operations the intended student actually needs: convolution, matmul/batched matmul, normalization, softmax, reshape/transpose, gather/slice, and causal-mask operations. Any unsupported attention operations require a custom fused kernel or a different graph decomposition.

### C. NNAPI device discovery (first accelerator inventory)
On Android 10, enumerate ANeuralNetworksDevice entries and log name, type and version string. If a Qualcomm accelerator is listed, compile a tiny INT8 fully-connected/convolution graph explicitly for that device where the API/driver permits. Record partitioning and actual execution latency. Compare with CPU and GPU.
- Device absent: do not pursue NNAPI DSP acceleration on this firmware.
- Device present but compile fails: preserve the exact error and test supported ops only.
- Device present and executes: verify with profiling/driver evidence; latency alone is not proof of DSP execution.

### D. Hexagon / Qualcomm SDK (conditional)
Only investigate a direct Hexagon delegate or Qualcomm SDK path after confirming a compatible runtime package, supported Android ABI/API, firmware driver and redistribution/license terms. Do not bundle legacy proprietary SDK components based only on chipset family.

### E. Vulkan / custom compute (fallback research)
Vulkan is available at the silicon capability level. A custom Vulkan compute backend could support fused attention/normalization/quantized kernels if driver features are present, but implementation cost is high. Do not choose it before the TFLite/NNAPI probes show a clear operator gap and a measurable reason.

## 3. Implications for ASTRA Balanced 200M

A generic Transformer with repeated matmul, layer normalization, softmax, gather and causal masking is not automatically a good fit for the TFLite GPU delegate's documented operator set. The student should be co-designed with the chosen runtime:
- use mobile-friendly convolutional or linear-attention blocks where they preserve required temporal behavior;
- fuse normalization/attention/matmul into custom kernels where justified;
- keep trained text cross-attention active, not merely pass text tensors through;
- bound context length and KV-cache growth;
- stage text encoder, generator and decoder if simultaneous residency causes memory peaks;
- use FP16 GPU path as an initial test and INT8 CPU/Hexagon path only where measured support exists.

Do not make the architecture depend on a backend operator that has not been verified on the actual phone.

## 4. Device diagnostic data required

Collect on the Redmi Note 7:
1. Android build fingerprint, API level, ABI.
2. ro.hardware, ro.board.platform, GPU renderer/version and OpenCL platform/device/version.
3. NNAPI device list: name, type, driver version.
4. available RAM (MemAvailable), app process PSS/RSS baseline.
5. free storage.
6. TFLite GPU delegate creation and operator-partition report.
7. CPU/GPU/NNAPI microbenchmark results with warm-up and repeated runs.

For GPU information, use a tiny Android diagnostic APK/native probe if shell tools do not expose EGL/OpenCL details. Do not ask the user to install random driver packages or root the phone.

## 5. Decision gate

No inference backend is selected yet. Expected order:
1. CPU baseline;
2. TFLite GPU delegate operator coverage;
3. NNAPI device inventory and tiny INT8 graph;
4. Hexagon SDK only if an actual compatible driver/runtime is found;
5. Vulkan custom backend only if justified.

**Do not claim Adreno, Hexagon, NNAPI, or TFLite acceleration until the Redmi Note 7 itself reports the relevant backend and a benchmark confirms execution.**

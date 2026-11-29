# ASTRA REDMI I2V ENGINE — candidate review (2026-11-29)

## Scope

Target device: Redmi Note 7, Snapdragon 660 / Adreno 512, 4 GB RAM, Android 10, ARM64.
Hard requirement: actual image-conditioned neural synthesis of new video frames. Camera transforms, optical flow, frame interpolation, and prompt-only T2V are not substitutes.

This review supplements `MOBILEI2V_UPSTREAM_AUDIT.md`. It is a research gate, not a claim that any candidate runs on the target phone.

## Candidate findings

### 1. Qualcomm Mobile Video Diffusion (MobileVD) — strongest architectural lead, unavailable deployment package

Primary sources:
- https://qualcomm-ai-research.github.io/mobile-video-diffusion/
- https://openaccess.thecvf.com/content/ICCV2025/html/Yahia_Mobile_Video_Diffusion_ICCV_2025_paper.html
- https://github.com/Qualcomm-AI-research/mobile-video-diffusion

The paper describes a true I2V model derived from Stable Video Diffusion's spatio-temporal UNet. Its optimizations are directly relevant to constrained hardware: 512x256 output, temporal multi-scale representations, channel and temporal-block pruning, and adversarial fine-tuning to one denoising step. The paper reports 14 frames at 512x256 in 1.7 seconds on Xiaomi 14 Pro.

Important blocker: the public GitHub repository is the project-page source, not the model implementation. The project page still labels code and checkpoint as “soon”. Therefore there is no verified downloadable inference graph/checkpoint to port at this time. Also, Xiaomi 14 Pro results cannot be projected onto Snapdragon 660.

Decision: keep as the primary research watch. Do not write an Android runtime against a nonexistent public checkpoint.

### 2. SnapGen-V — efficient mobile video, but not a verified I2V candidate

Primary sources:
- https://snap-research.github.io/snapgen-v/
- https://openaccess.thecvf.com/content/CVPR2025/html/Wu_SnapGen-V_Generating_a_Five-Second_Video_within_Five_Seconds_on_a_CVPR_2025_paper.html

The paper reports a 0.6B-parameter model, four denoising steps, and a five-second clip in 4.12 seconds on iPhone 16 Pro Max. Its architecture-search and adversarial-distillation ideas are useful. However, the published project describes prompt-driven video generation and does not establish an image-conditioned I2V interface or weights. It is not accepted as the engine for this project unless a real I2V checkpoint and conditioning path are verified.

Decision: architecture reference only; reject as a direct I2V integration for now.

### 3. Kandinsky 5.0 Video Lite I2V — genuine I2V, still far outside the device budget

Primary source:
- https://github.com/kandinskylab/kandinsky-5

The repository lists a dedicated 5-second I2V Lite checkpoint. The Lite video family is 2B parameters; its published 5-second distilled T2V checkpoint uses 16 steps and reports 35 seconds on an NVIDIA H100 80 GB. The I2V Lite entry is listed at 100 steps and 139 seconds on the same H100 setup. These are server-GPU figures, not mobile measurements.

Decision: useful reference for I2V conditioning and quality, not a plausible direct Snapdragon 660 deployment.

### 4. MobileWan — valuable memory strategy, wrong hardware tier and task fit not yet established

Primary source:
- https://qualcomm-ai-research.github.io/MobileWan/

MobileWan reformulates a 5B video DiT as chunk-wise recurrent inference, combines causal linear attention, head pruning, step distillation, and decoder optimization. Reported results are on Snapdragon 8 Gen 5. The public page describes video generation, but the current material does not establish a Redmi 660 Android runtime or an I2V image-conditioning package.

Decision: retain as a systems research reference only. No direct port.

### 5. Android projects with Qualcomm NPU backends

Nightmare Mobile and Local Dream explicitly gate supported NPU features to much newer Snapdragon tiers (e.g. Snapdragon 888+ / 8 Gen 3+) and Android versions newer than this target. Their QNN/Hexagon paths are not a valid assumption for Snapdragon 660 / Android 10.

Decision: do not depend on modern QAIRT/QNN NPU execution on this phone. A candidate must have a viable Vulkan/OpenCL or CPU backend compatible with Adreno 512 / ARM64 Android 10.

## Updated engineering decision

No publicly verified candidate found in this pass satisfies all four requirements simultaneously:
1. genuine I2V conditioning;
2. downloadable weights and executable inference implementation;
3. a runtime compatible with Snapdragon 660 / Adreno 512 / Android 10;
4. a credible memory and latency budget for 4 GB RAM.

The next technical path is therefore evidence-first:

1. Keep MobileI2V as the only currently accessible small (0.27B) genuine I2V model candidate, but do not trust the previously audited ONNX console implementation. Repair must begin from upstream PyTorch semantics and conditioning parity, not from the questionable ONNX wrapper.
2. Monitor MobileVD for its actual checkpoint and inference code. If released, inspect exact graph, weights, license, operators, and conversion path before integration.
3. Prototype a reduced-resolution, short-frame-count export on a desktop/CI environment first. Measure peak activation memory, not just checkpoint size. Sequentially load/unload VAE, text encoder, denoiser, and decoder where possible.
4. Test Vulkan execution and operator coverage against Adreno 512. Treat CPU fallback as a diagnostic, not an assumed usable video runtime.
5. Add deterministic conditioning tests: same seed/image with different prompts must change the generated output if prompt guidance is claimed; same seed/prompt with different source images must change the generated output. Compare intermediate tensors and final decoded frames.
6. Only then connect the tested inference module to the Android app's Generate button and MP4 encoder.

## Status

- Android project scaffold and CI APK build: completed.
- Genuine neural I2V inference in the Android app: not implemented.
- Snapdragon 660 runtime compatibility: unverified.
- On-device generation: not tested.
- This document records a research decision, not a compatibility claim.

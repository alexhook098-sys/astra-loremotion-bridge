# Model selection and feasibility gate

Date: 2026-11-29

## Candidate matrix

| Candidate | Task | Evidence | Redmi 660 verdict |
|---|---|---|---|
| HUST MobileI2V | Native image-to-video | Public 270M denoiser, public checkpoint and inference; paper claims mobile deployment | Primary research candidate, not yet proven on this device |
| SnapGen-V | Text-to-video | Mobile-oriented 0.6B video model in public research | Not selected: published task is T2V, not the required image-conditioned pipeline |
| Kandinsky 5 Video Lite | T2V and separate I2V variants | 2B-class video family | Too large for a 4 GB handset; no Snapdragon 660 deployment evidence |
| DreamLite | Text-to-image / image editing | 0.39B image model | Not an I2V model; excluded |

## Why MobileI2V is the first candidate, not a compatibility claim

The upstream HUST project describes a 270M hybrid-attention denoiser and a two-step distilled sampler. Its inference configuration is not a single 270M file:
- Denoiser checkpoint: `hybrid_371.pth`
- Video VAE (encoder side): separate video-vae assets
- Text encoder: Qwen2-0.5B, 300-token context, 896 caption channels
- Turbo-VAED decoder: separate decoder checkpoint
- 17 output frames in the documented example

The official repository's published deployment folder is Core ML oriented (iOS 18 target), not an Android/Adreno 512 runtime. Thus we must build and validate a different Android execution path. The public mobile speed figure is not a benchmark for Snapdragon 660.

## Device facts and implication

Snapdragon 660 / Adreno 512 supports Vulkan and OpenCL 2.0 according to Qualcomm's product brief. That gives possible compute APIs, not proof that the model's operators can execute efficiently on this GPU. Hexagon 680 is present, but modern Qualcomm QNN/HVX support cannot be assumed for this older platform.

## Required next experiments (in order)

1. Export exact upstream denoiser graph and record all inputs/outputs, shapes, dtypes, dynamic axes, and operator set. Reject exports that prune prompt or image conditioning.
2. Produce numerical parity report against upstream PyTorch for at least two inputs and both denoising boundaries.
3. Measure peak memory per component on a workstation with the exact proposed precision; estimate phone memory only after including runtime overhead and Android process budget.
4. Build Android ARM64 CPU baseline first. Only add Vulkan/OpenCL backend if operator coverage and parity pass.
5. On-device smoke test with low spatial resolution and minimum legal temporal length, then progressively raise dimensions/frame count.
6. Only after real neural output is verified, enable MP4 export.

## Release gates

- No placeholder model or synthetic motion path may enable Generate.
- Every shipped model file must have source URL, license, SHA-256, byte size, and tensor contract.
- Any unsupported GPU op must be visible in diagnostics; backend labels must reflect actual execution provider.
- A successful CI APK is only an app-build pass, never a device/model pass.
# Android I2V Candidate Audit — 2026-11-29

This addendum records a focused review of newly surfaced Android/mobile video projects. It does not change the deployment gate: ASTRA must produce genuinely new neural video frames conditioned on the supplied image; zoom, pan, frame interpolation, or a placeholder MP4 encoder do not qualify.

## 1. Qualcomm MobileWan — important architecture reference, not a Redmi candidate

Project: https://qualcomm-ai-research.github.io/MobileWan/
Paper: arXiv:2607.06173 (2026)

The project page describes a 5B-parameter Wan2.2-derived video diffusion transformer, converted to chunk-wise autoregressive/recurrent inference with causal linear attention, head pruning, step distillation (three steps in the reported ablation), and optimized VAE decoding. It reports 5-second 480x832 at 16 FPS and 20-second end-to-end latency on a Snapdragon 8 Gen 5-class commercial mobile platform.

Assessment:
- This is significant evidence that large video diffusion can be restructured for mobile memory constraints.
- It is not evidence that the same system runs on Snapdragon 660 / Adreno 512 / 4 GB RAM.
- The public abstract/project description is about video generation; this audit did not establish a released, tested image-conditioned I2V interface for the published checkpoint.
- Even if weights and code are public, the hardware/runtime gap is decisive for this target.

Decision: retain as an architectural research reference only. Do not integrate into the Redmi runtime.

## 2. LocalMotion — Android I2V-labelled prototype, inference core not delivered

Repository: https://github.com/Tiggy-Chan/LocalMotion

The README calls it an on-device image-to-video Android prototype targeting Snapdragon 8 Gen 3. It documents an Android app, native sidecar, runtime bundle installer, health check, SD1.5 conversion scaffolding, and a placeholder local fallback that imports an image, performs lightweight prompt-driven stylization, reports progress, and encodes MP4.

Crucial README caveats:
- QNN SDK assets and model weights are not shipped.
- Native inference core remains gated by Qualcomm SDK-bound code that is not committed.
- The first realistic NPU milestone is SD1.5 text-to-image/image-to-image, not video generation.

Decision: not a usable I2V implementation and not a Redmi-compatible candidate. Useful only as an Android packaging/sidecar design reference. Do not copy its placeholder clip path as ASTRA generation.

## 3. Nightmare Mobile — real on-device video ecosystem, but incompatible hardware tier

Repository: https://github.com/cjml555/nightmare-mobile

The public project description requires Android 12+, arm64, and a Snapdragon Hexagon NPU. Its capability matrix places basic SD1.5 at Snapdragon 888+, and video generation on Snapdragon 8 Elite-class devices; other branches/forks describe similar newer-chip requirements. The project is not a route to Adreno 512 / Snapdragon 660.

Decision: exclude as a runtime candidate for Redmi Note 7. It may provide implementation references for Qualcomm NPU model packaging and device gating, but not a usable engine for this phone.

## 4. Updated candidate decision

| Candidate | Genuine I2V established? | Runnable weights/runtime established? | Redmi 660 fit |
|---|---|---|---|
| HUST MobileI2V 0.27B | Yes, image latent is clamped as reference in the upstream inference path | Base checkpoint/code exist; no verified ready two-step distilled checkpoint; Android port not established | Unproven; memory/runtime risk high |
| Qualcomm MobileWan 5B | Not established by the reviewed public description | Project links code/checkpoint; device demo is on newer Qualcomm hardware | No |
| LocalMotion | Claimed by project positioning, but README says inference core is still gated/uncommitted | No complete I2V inference runtime/weights in repo | No; targets SD 8 Gen 3 |
| Nightmare Mobile | Project includes video generation features, but its stated chip tiers are much newer | App/runtime ecosystem exists for supported chips | No; video tier Snapdragon 8 Elite |

## 5. Engineering decision for ASTRA

Do not pivot to a fake video path. Continue with two parallel tracks:

1. **MobileI2V reference correctness:** reproduce the official base-model inference on a suitable CUDA workstation/cloud GPU, capture exact tensor shapes, prompt-conditioning behavior, memory, output, and checkpoint provenance. Only then test a compact deployment path.
2. **Alternative model search:** require all of: explicit image-conditioning path, downloadable inference weights, reproducible inference code, exportable runtime (ONNX/CoreML/QNN/ggml or equivalent), license clarity, and credible memory measurements. A paper's parameter count or a polished Android shell is not enough.

A separate tiny frame-prediction/autoregressive model could be evaluated only if it genuinely generates new frames from the input image and can preserve identity/scene; it must be labelled as a different model class, not represented as MobileI2V diffusion.

## Sources reviewed

- https://qualcomm-ai-research.github.io/MobileWan/
- https://github.com/Tiggy-Chan/LocalMotion
- https://github.com/cjml555/nightmare-mobile
- https://github.com/hustvl/MobileI2V

Status: research update only. No claim of Redmi-device inference or successful ASTRA I2V generation.

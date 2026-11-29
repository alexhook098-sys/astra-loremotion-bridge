# Large I2V Frameworks — Exclusion Audit — 2026-11-29

Purpose: prevent ASTRA from mistaking a general inference framework or an open I2V checkpoint for a feasible Android/Redmi deployment.

## LightX2V

Repository: https://github.com/ModelTC/LightX2V

LightX2V is an actively developed, Apache-2.0 inference framework supporting multiple video and multimodal model families, quantization, few-step inference, caching, offloading, and parallel execution. Its October 2026 notes describe four-step autoregressive Wan2.1/Wan2.2 inference and real-time profiles for RTX 5090 and H100/H200; its local app support described in the README is for MacBook image models.

Assessment:
- Useful framework for workstation/cloud reference experiments and optimized GPU inference.
- The reviewed project documentation does not establish an Android/Adreno 512 backend or a Snapdragon 660 memory/runtime profile.
- Supported video models remain far beyond the target phone's memory and compute envelope.

Decision: possible workstation research tool only; not an Android runtime candidate.

## Tencent HunyuanVideo-I2V

Repository: https://github.com/Tencent-Hunyuan/HunyuanVideo-I2V

The official project provides PyTorch model definitions, pretrained weights, and inference/sampling code. Its I2V architecture explicitly combines semantic image tokens from a multimodal encoder with video latent tokens, using token replacement to incorporate the reference image. This is a genuine I2V model, not an animation-only tool.

Assessment:
- Correct task capability and public inference assets are established.
- It is a large video diffusion system, not a sub-billion-parameter mobile model.
- No Android/Adreno 512 deployment path or 4 GB device memory budget was found in the reviewed project.

Decision: exclude from Redmi deployment; retain as a reference for image-token conditioning and first-frame identity preservation.

## HunyuanVideo 1.5 I2V

Official report: https://arxiv.org/abs/2511.18870

The report describes a unified T2V/I2V model at 8.3B parameters. This is not a plausible candidate for Snapdragon 660 / 4 GB RAM.

Decision: exclude.

## Updated search conclusion

The new search did not uncover a better ready-to-run candidate than HUST MobileI2V for the Redmi target. MobileI2V remains the only inspected candidate here with a genuinely small (0.27B denoiser) I2V architecture, but its complete dependency stack, inference correctness, Android backend, distilled checkpoint availability, and memory use still need validation.

The next rational milestone is not another UI scaffold. It is a reproducible upstream MobileI2V GPU reference run with:
- exact checkpoint and dependency hashes;
- fixed reference image and prompt;
- saved input/output tensor shapes;
- measured peak VRAM/RAM and runtime;
- frame-by-frame output inspection;
- explicit test that changing prompt changes generated motion;
- license verification for every checkpoint and decoder asset.

Only after that baseline should we design an Android runtime or decide that Snapdragon 660 is below the practical floor.

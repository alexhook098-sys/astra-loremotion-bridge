# MobileI2V upstream export audit

Reviewed upstream files on 2026-11-29:
- `README.md`
- `configs/mobilei2v_config/MobileI2V_300M_img512.yaml`
- `scripts/inference_i2v.py`
- `deployment/coreml/export.py`
- `deployment/coreml/transformer.py`
- `deployment/coreml/vae.py`
- `deployment/coreml/test_coreml.py`

## Findings

### Upstream PyTorch inference
- The official inference encodes the reference image with the video VAE.
- It inserts the reference latent into the first temporal latent frame (`z[:, :, :1]`).
- It passes `guide_image=ref_image` to the sampler.
- It computes Qwen2 text embeddings and passes them to the sampler as `condition`.
- The published config uses 17 frames, latent channels 128, temporal VAE downsample 8, spatial downsample 32, Qwen2-0.5B, max text length 300, and caption channels 896.

### Published Core ML transformer export
- Exporter inputs are `hidden_states`, `timestep`, `cond_mask`, `flow_score`.
- There is no separate reference-image input; reference information must already be represented in `hidden_states` and `cond_mask`.
- There is no text-embedding input to the exported transformer.
- `transformer.py` retains caption projection and caption norm modules for checkpoint compatibility, but its own comment says the hybrid has no cross-attention and output does not depend on text embeddings.
- Therefore the published Core ML transformer export is not prompt-conditioned, even though the full upstream PyTorch inference computes text embeddings and passes them to the sampler.
- Core ML exporter explicitly targets iOS18 and uses Core ML conversion. It is not an Android/ONNX/Vulkan export path.

## Engineering decision

Do not wire the published Core ML transformer export into the Android Generate button and label it text-guided I2V. That would silently discard the prompt. Treat it only as a possible image-conditioned denoising reference, subject to numerical parity and device feasibility.

Before selecting MobileI2V for Android, implement an explicit conditioning audit:
1. Identify the exact upstream model/sampler code path that consumes `guide_image` and text embeddings.
2. Prove which conditions affect transformer output and which are applied by the sampler outside the transformer.
3. Build deterministic tests: same seed + same image + different prompt; same seed + different image + same prompt. Record output tensor deltas at each stage.
4. Preserve the true upstream conditioning semantics in any Android graph. Do not fabricate prompt support.
5. Compare PyTorch vs exported runtime numerically on fixed tensors.

## Status

MobileI2V remains a research candidate, not the selected Android runtime. Image conditioning exists in the upstream pipeline; text influence in the published Core ML transformer export is absent. Snapdragon 660 feasibility remains untested.
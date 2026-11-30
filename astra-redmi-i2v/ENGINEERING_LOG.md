# ASTRA REDMI I2V ENGINE — Engineering Log

**Status:** architecture investigation / mobile feasibility  
**Working branch:** `feature/astra-redmi-i2v-engine`  
**Upstream reference:** [hustvl/MobileI2V](https://github.com/hustvl/MobileI2V)  
**Target device:** Redmi Note 7 — Snapdragon 660, Adreno 512, 4 GB RAM, Android 10

This log is the durable source of truth for the investigation. Update it when evidence changes. Do not treat an unverified hypothesis as a result.

## 1. Product objective

Build a genuine on-device image-to-video engine for ASTRA. A source image and a text prompt must condition a neural video-generation process that creates new frames. The generated motion should respond to the prompt while preserving the source subject and scene.

The following are **not** substitutes for neural I2V:
- zoom, pan, or other camera-only animation;
- simple image warping;
- Optical Flow alone;
- frame interpolation alone.

Optical Flow / RIFE may be used as post-processing after neural frames have been generated.

## 2. Target hardware and validation rule

Target: Redmi Note 7, Snapdragon 660 / Adreno 512, 4 GB RAM, Android 10.

No successful inference on this device has been demonstrated yet. Do not claim Android/Redmi compatibility until a real on-device test measures model loading, peak memory, generation latency, output validity, and thermal/stability behavior.

## 3. Upstream MobileI2V architecture — inspected facts

Repository: `hustvl/MobileI2V`.

The inspected configuration `configs/mobilei2v_config/MobileI2V_300M_img512.yaml` selects:
- model factory: `Mobiledit_300M_P1_D16`;
- MobileDiT depth 16, hidden size 1152, patch size 1, 16 heads;
- `attn_type: linear`, `linear_head_dim: 32`;
- `ffn_type: glumbconv`, `mlp_ratio: 2.5`;
- Qwen2-0.5B text encoder, caption channels 896, max length 300;
- video VAE with latent dimension 128;
- configured image dimensions 720 × 1280 and 17 frames.

The factory definition inspected in `diffusion/model/nets/mobiledit.py` is:
```python
def Mobiledit_300M_P1_D16(**kwargs):
    return Mobiledit(depth=16, hidden_size=1152, patch_size=1, num_heads=16, **kwargs)
```

The model package `diffusion/model/nets/__init__.py` imports `.mobiledit`, which is the package-level registration path observed in source.

### 3.1 Text-conditioning path in inference

In `scripts/inference_i2v.py`, the inference path:
1. tokenizes prompts with the configured tokenizer;
2. runs the tokens through the text encoder;
3. builds `caption_embs` and attention masks;
4. creates `FlowEuler(model, condition=caption_embs, uncondition=null_y, ...)`;
5. samples using the reference-image latent as `guide_image`.

Therefore, text is prepared and passed into the sampler in the inspected inference code. This alone does **not** prove that every MobileDiT block uses it.

### 3.2 Cross-attention concern

In the inspected MobileDiT source, the active stack was identified as 14 `SanaBlock_cross` blocks and 2 `SanaBlock_vanila` blocks.

In the inspected definitions, cross-attention construction/calls in these block variants were commented out. The generic `SanaBlock` implementation contains a cross-attention path, but that is not evidence that the selected MobileDiT stack invokes it.

This is a significant unresolved conditioning concern. Do not simply uncomment cross-attention: the selected checkpoint may not contain corresponding trained weights. Newly initialized attention weights would not restore trained prompt control.

Next verification: inspect the exact forward path through `FlowEuler`, the model wrapper, `Mobiledit.forward`, and the loaded checkpoint keys.

## 4. Checkpoint provenance — unresolved

The upstream `test.sh` explicitly passes:
```sh
--model_path=./model/hybrid_371.pth
```

The README inference example also passes this path. The inference dataclass has a different Sana 1.6B default, but the documented test script overrides it with `hybrid_371.pth`.

In the inspected Colab session, `/content/MobileI2V/model` did not exist and no `hybrid_371.pth` was found. Thus that session could not independently inspect the checkpoint.

**Important:** the previous successful A/B inference experiment was recorded as using a 267M-parameter MobileDiT and produced identical outputs for two different prompts (same seed and settings). However, checkpoint provenance for that experiment must be re-established before attributing the result to the official `hybrid_371.pth`. The A/B result demonstrates zero observed pixel difference in that specific runner/test, not a universal claim about all MobileI2V inference paths.

## 5. Previous laboratory results (Tesla T4 only)

A previous Colab run recorded:
- MobileDiT: 267,218,048 parameters;
- checkpoint load: 198 tensors matched; generated `pos_embed` was missing; no shape mismatch was reported;
- Qwen output: `[2, 300, 896]`;
- MobileDiT forward output: `[2, 128, 3, 23, 40]`, finite;
- VAE encode/decode completed;
- full neural I2V run: 30 diffusion steps, 17 frames, output tensor `[1, 3, 17, 736, 1280]`, finite;
- MP4 output: 1280 × 720, 8 FPS, 17 frames, 2.125 seconds.

These are historical Tesla T4 laboratory observations. They do not establish mobile-device feasibility, robust prompt control, or production readiness.

### A/B prompt test

Same source image, seed 42, 30 steps, CFG 4.5. Two distinct prompts were tested. Both output tensors had the same shape and finite values; measured mean absolute pixel difference was 0 and maximum difference was 0.

Interpretation: the tested runner produced identical outputs under those two prompts. Root cause remains open pending confirmation of checkpoint provenance and end-to-end conditioning use.

## 6. Mobile engineering principles

- Do not restart full Colab setup for source inspection.
- Keep source analysis, scripts, notes, and reproducible test definitions in this GitHub branch.
- Use Colab only for bounded experiments that require GPU execution.
- Avoid large dependency installs unless a specific experiment requires them.
- Do not optimize only by shrinking parameter count. Measure prompt control, motion quality, identity preservation, memory, and latency.
- Do not add untrained conditioning layers and describe them as working.
- Keep the upstream model/license notices and preserve attribution when adapting code.

## 7. Work plan

### Phase A — close the architecture audit
- Trace `FlowEuler` conditioning into the model call.
- Trace `Mobiledit.forward` and the exact active block implementations.
- Verify whether the selected checkpoint has any trained text-conditioning weights.
- Reconcile the previous A/B runner with the official inference entry point and checkpoint.

### Phase B — define ASTRA MobileI2V Lite
- Identify the actual runtime bottlenecks: text encoder, denoiser, VAE, attention, temporal/spatial tokens.
- Evaluate viable Android execution backends for Snapdragon 660 / Adreno 512 before choosing one.
- Design a mobile configuration with explicit memory and latency budgets.
- Preserve genuine image and prompt conditioning; if a new architecture requires training/distillation, state that requirement.

### Phase C — implementation and measurement
- Implement behind the ASTRA feature branch, not `main`.
- Add repeatable tests for prompt sensitivity, source identity, motion, output integrity, memory, and latency.
- Validate on the actual Redmi Note 7 before making device-support claims.

## 8. Current status snapshot

| Area | Status |
|---|---|
| Upstream model/config inspected | Confirmed |
| Text embeddings prepared and passed to FlowEuler | Confirmed in inference source |
| Selected MobileDiT blocks use trained cross-attention | Not established; inspected calls appear disabled |
| `hybrid_371.pth` used in documented upstream command | Confirmed |
| Checkpoint available for current inspection | No |
| Previous A/B test prompt sensitivity | No difference observed in that test |
| Redmi Note 7 inference | Not tested |
| ASTRA production integration | Not implemented |

**Next action:** complete the static conditioning trace and checkpoint-key audit from persistent source; do not rebuild the Colab environment merely to repeat source inspection.

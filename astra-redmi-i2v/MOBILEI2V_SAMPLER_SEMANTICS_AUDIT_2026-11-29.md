# MobileI2V Sampler Semantics Audit
Date: 2026-11-29
Upstream: https://github.com/hustvl/MobileI2V
Source inspected: diffusion/flow_euler_sampler.py and scripts/inference_i2v.py

## Confirmed sampler behavior

1. Classifier-free guidance is always enabled in FlowEuler (`do_classifier_free_guidance = True`). The unconditional and conditional text embeddings are concatenated, and latent input is duplicated along batch dimension.
2. The sampler constructs `cond_mask` with shape `[batch_size, frames*H*W]`, setting the first spatial frame region to 1.
3. The model is called with latent input, timestep, `guide_image`, prompt embeddings, `cond_mask`, flow score and model kwargs.
4. After every scheduler Euler update, the sampler overwrites the first latent frame with `guide_image` using `torch.lerp(..., 1.0)`. This is a hard reference-frame clamp, not a soft similarity penalty.
5. The sampler returns latents after the final denoising update and clamp.

## Important unresolved shape question
The CFG path doubles `latent_model_input` to batch 2, while the guide image is not duplicated in the sampler (the source contains a commented-out guide_image duplication line). The model call therefore receives a doubled latent batch and a single-image guide tensor. This may be intentionally broadcast/handled inside the model, but it must be verified against the exact model forward implementation and a real batch-1 run. Do not infer that it is a bug without that inspection.

## Prompt-conditioning interpretation
The sampler genuinely passes concatenated unconditional/conditional prompt embeddings into the model. This is stronger evidence than the inference wrapper alone. However, the wrapper's `config.prompt` plumbing and the model's actual use of prompt embeddings still need a controlled test. In particular, the Core ML hybrid export reviewed separately has a reduced forward signature without text embeddings; conclusions about that export must not be transferred to the PyTorch model without proof.

## ASTRA reference harness assertions
- Assert `latents.shape[0] == 1` for the first controlled run.
- Log `latent_model_input`, `guide_image`, `prompt_embeds`, `cond_mask`, and `noise_pred` shapes and dtypes on the first step.
- Verify model forward accepts the CFG batch/guide batch relationship; if not, make the smallest explicit, documented correction in an ASTRA patch.
- After every scheduler step, assert max absolute difference between `latents[:, :, :1]` and `guide_image` is exactly zero (or within dtype tolerance after cast).
- Run same seed/image with two materially different prompts; compare only generated frames after the reference frame.
- Run same prompt/image with two seeds as a control.
- Record peak VRAM and per-stage timing; preserve all 17 frames for inspection.

## Decision
The sampler source confirms per-step hard clamping of the reference latent and explicit prompt-embedding input to the model. It does not yet establish that prompt text affects generated motion in the published PyTorch checkpoint. That remains a measured test, not an assumption.

Status: static source audit only. No GPU execution or output video claimed.
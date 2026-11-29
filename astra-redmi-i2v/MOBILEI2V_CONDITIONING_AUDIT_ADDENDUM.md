# MobileI2V conditioning audit — sampler-level correction (2026-11-29)

This addendum follows inspection of the exact upstream `diffusion/flow_euler_sampler.py` and the current `scripts/inference_i2v.py`. It refines, rather than replaces, the earlier audit.

## What the upstream sampler actually does

In `scripts/inference_i2v.py`:
1. The input image is VAE-encoded to `ref_image`.
2. Random video latents are initialized.
3. The first temporal latent is replaced by the reference latent: `z[:, :, :1] = torch.lerp(z[:, :, :1], ref_image, 1.0)`.
4. The sampler receives both `guide_image=ref_image` and text `condition=caption_embs`.

In `diffusion/flow_euler_sampler.py`:
1. It concatenates unconditional and conditional text embeddings for classifier-free guidance.
2. It creates `cond_mask` with the first temporal latent frame marked as conditioned.
3. It calls the model with latent input, timestep, guide image, prompt embeddings, condition mask, flow score, and model kwargs.
4. After every Euler scheduler step, it hard-restores the first latent frame from `guide_image`.

Thus image conditioning is not merely an initial seed: the first latent frame is clamped back to the encoded reference after each denoising step, while the condition mask identifies that frame.

## Important prompt-conditioning distinction

The upstream sampler does pass conditional/unconditional prompt embeddings to its model call. However, the published Core ML hybrid transformer implementation has a forward signature of only:
`forward(hidden_states, timestep, cond_mask, flow_score)`.
Its source explicitly says the hybrid has no cross-attention and its output does not depend on text embeddings. Its caption projection/norm modules are retained only for checkpoint compatibility.

Therefore:
- Full upstream inference code prepares and passes text embeddings to the model call.
- The published Core ML transformer graph does not consume text embeddings.
- The exported graph preserves image conditioning through first-frame latent clamping / `cond_mask`, but does not establish prompt-guided motion control.
- Do not claim that the Core ML transformer export supports prompt-conditioned I2V.

## New upstream availability detail

The current upstream README now reports that distillation code was open-sourced on 2026-05-20, in addition to the base model code. The repository also documents Core ML deployment and an iOS demo requiring iOS 18 / Xcode 16+. This improves research reproducibility but does not provide an Android/Adreno 512 runtime.

The Hugging Face model repository currently lists `hybrid_371.pth` at approximately 1.07 GB. This is only the transformer checkpoint; it is not the total runtime footprint. VAE, text encoder, activations, temporary tensors, and decoder still matter.

## Next experiment gate

Before any port:
1. Inspect the current distillation branch and determine whether the distilled checkpoint changes prompt-conditioning semantics or only reduces denoising steps.
2. Run upstream PyTorch deterministic A/B tests:
   - fixed seed + fixed image + different prompts;
   - fixed seed + different images + fixed prompt.
3. Compare latent tensors immediately before/after the transformer and after the sampler's reference-frame clamp.
4. Compare the exact checkpoint and Core ML export on identical inputs; record numerical error and image-conditioning preservation.
5. Only then design ONNX/Vulkan export. The Core ML graph is a reference architecture, not an Android artifact.

## Status

This confirms a genuine image-conditioned latent video-generation path in upstream MobileI2V. It does not prove prompt-conditioned output in the published Core ML graph, nor compatibility or practical speed on Snapdragon 660. No on-device claim is made.

# ASTRA REDMI I2V — Compact Student Budget v1

**Date:** 30 Nov 2026  
**Branch:** `feature/astra-redmi-i2v-engine`  
**Status:** research specification; no trained student or Redmi benchmark exists.

## 1. Objective and constraints

Design a genuine prompt-controlled image-to-video student for Redmi Note 7 (Snapdragon 660 / Adreno 512 / 4 GB RAM / Android 10). The model must synthesize new frame latents from both source-image conditioning and text-to-motion conditioning. Camera-only animation, image warping, Optical Flow, and interpolation are not generation substitutes.

The complete on-device budget includes the text path, image/latent encoder, temporal generator, frame-refinement head, decoder, runtime, activations, caches, and Android process overhead. A parameter budget that omits the VAE/decoder or text encoder is invalid.

All figures below are design estimates, not measured performance or quality claims.

## 2. Parameter-budget scenarios

| Component | Lite 100M | Balanced 200M | Quality 300M |
|---|---:|---:|---:|
| Compact text encoder | 15M | 25M | 40M |
| Image encoder / latent tokenizer | 12M | 20M | 30M |
| Causal temporal Transformer | 8M | 24M | 50M |
| Conditional frame-refinement head | 20M | 45M | 65M |
| Mobile frame decoder | 35M | 75M | 95M |
| Embeddings, projections, norms, misc. | 10M | 11M | 20M |
| **Total** | **100M** | **200M** | **300M** |

The component allocations are target envelopes, not pre-existing checkpoints. The decoder and refinement head are substantial because the system must decode convincing new frames, not merely predict a small motion vector.

## 3. Temporal-core sizing sanity check

For a conventional Transformer block with:
- self-attention Q/K/V/output: approximately 4d²;
- text cross-attention Q plus K/V plus output: approximately 4d²;
- SwiGLU-style FFN with inner width approximately 2.67d: approximately 8d²;

the rough total is 16d² parameters per block, excluding norms and small biases.

| Variant | Width d | Blocks | Approx. temporal-core parameters |
|---|---:|---:|---:|
| Lite | 256 | 8 | 8.39M |
| Balanced | 384 | 10 | 23.59M |
| Quality | 512 | 12 | 50.33M |

These values fit the temporal-core allocations above. Use 4–8 heads depending on width, head dimension chosen for backend support. The active forward path must actually consume trained text embeddings through cross-attention (or another trained conditioning path). No dead prompt tensor pass-through.

## 4. Weight storage / resident weight lower bound

| Total parameters | FP16 weights | INT8 weights |
|---:|---:|---:|
| 100M | ~200 MB | ~100 MB |
| 200M | ~400 MB | ~200 MB |
| 300M | ~600 MB | ~300 MB |

Decimal MB, before tensor metadata, alignment, quantization scales, temporary conversion buffers, and runtime copies. INT8 weight storage does not imply all activations/operators can run INT8. A mixed-precision implementation may retain selected layers or activations in FP16/FP32.

## 5. KV-cache estimate

For causal attention, approximate cache bytes:

`2 × layers × cached_tokens × hidden_width × bytes_per_element × batch`

The leading 2 is K and V. Example Balanced configuration:
- 10 layers;
- hidden width 384;
- 4 previous latent frames;
- 16×16 spatial tokens per latent frame = 1,024 cached tokens;
- FP16 cache (2 bytes);
- batch 1.

Result: approximately 15.7 MB. If conditional/unconditional CFG duplicates the cache batch, approximately 31.5 MB. At 32×32 tokens per latent frame, the same context costs approximately 62.9 MB at batch 1, or 125.8 MB at batch 2.

This is only the KV cache. It excludes current-chunk activations, attention workspace, VAE feature maps, image/text embeddings, and runtime buffers. Avoid full-sequence quadratic attention where a causal/linear or chunked implementation is appropriate. Do not retain unbounded history: use a bounded temporal context and a compact persistent scene anchor.

## 6. Initial runtime envelope (targets, not measurements)

Proposed initial experiment envelope for 256×256 output, low frame rate master, short temporal chunks, and bounded context:

| Memory category | Planning envelope |
|---|---:|
| Resident quantized model weights | 120–350 MB |
| Text/image conditioning tensors | 30–100 MB |
| KV cache | 16–65 MB |
| Denoiser/refinement activations and workspaces | 150–300 MB |
| Decoder activations / feature maps | 150–300 MB |
| Runtime, I/O, staging and safety buffers | 80–150 MB |
| **Indicative total** | **546–1,265 MB** |

This is a rough planning envelope, not a guaranteed peak. Components may overlap or be staged; actual peak depends on operator implementation, allocator behavior, image dimensions, precision, CFG, and whether text encoder/decoder are resident simultaneously. The 4 GB device RAM is shared with Android and other processes. The phone's actual available memory must be measured before fixing the cap.

**Initial process peak target:** aim for <= 0.8–1.2 GB; treat exceeding this as a redesign signal, not as a reason to assume the OS will accommodate it.

## 7. Recommended research target

Select **Balanced 200M as the primary student design target**, with Lite 100M as a fallback if measured memory/latency is too high. Do not start with Quality 300M.

Reasons:
1. 100M may force the decoder/refinement capacity too low and risk poor frame synthesis; this is a hypothesis to test, not a proven failure.
2. 200M leaves room for a real text path, source-image encoder, causal temporal core, and decoder while keeping INT8 weight storage around 200 MB.
3. 300M adds capacity but increases weights, activations, and latency before Adreno 512 support is established.

Initial model search point:
- output: 256×256;
- master generation: 8–12 FPS, target 3 seconds;
- chunk size: 4 latent temporal frames (subject to tokenizer/VAE temporal alignment);
- context: 2–4 previous latent frames plus persistent source-image/scene anchor;
- temporal core: width 384, 10 blocks, 6 heads (head dimension 64);
- trained text cross-attention in active blocks;
- INT8 weights where supported, FP16 activations initially;
- decoder evaluated separately for peak activation memory;
- optional RIFE/Optical Flow only after neural frames are produced.

The 8–12 FPS and 4-latent-frame chunk are experiment targets; they must be reconciled with the chosen temporal tokenizer's stride and training sequence format. Do not force an arbitrary RGB frame count onto a model with incompatible latent temporal alignment.

## 8. Training and validation requirements

Train/distill externally from a capable teacher; only the compact student stack is shipped to the phone. The training objective must jointly preserve:
- source identity and scene layout;
- prompt-to-motion sensitivity;
- temporal direction and coherent velocity;
- frame-to-frame consistency;
- chunk-boundary continuity.

Required tests before Android integration:
1. Prompt A/B: same image and seed, materially different motion prompts produce measurably different generated motion.
2. Image A/B: same prompt, different source images preserve distinct identities/layouts.
3. Blank/negative prompt and unconditional behavior are stable.
4. Temporal continuation: next chunk consumes multiple prior latent frames/context and does not reset motion.
5. Decode validity: no NaNs, malformed dimensions, corrupted MP4, or severe frame flicker.
6. Measure peak process RSS/PSS, load time, per-chunk latency, thermal throttling, and sustained multi-chunk behavior on the actual Redmi Note 7.

## 9. Risks / unknowns

- No selected tokenizer, text encoder, decoder, or runtime backend has yet been validated on Adreno 512.
- No training dataset, teacher, training recipe, or student checkpoint has yet been selected.
- Parameter count and quantized weight size do not predict generation latency by themselves.
- Snapdragon 660 performance and driver/operator coverage are unknown until on-device tests.
- A small model without enough training/distillation may be prompt-aware but visually weak; architecture alone does not guarantee quality.
- The Android process memory available at runtime is unknown and varies with system state.

## 10. Decision

Use Balanced 200M as the design point for research, Lite 100M as the fallback, and defer 300M. Next work should validate the operator/backend path and define a trainable student tensor architecture before writing Android inference code. Keep all compatibility claims pending a real Redmi Note 7 test.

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


## 9. Static conditioning trace — confirmed at source level

Source snapshot inspected: upstream commit `0063740743d06a60796242e650d7df8ba0a1b920`.

### 9.1 FlowEuler does pass conditional and unconditional embeddings

In `diffusion/flow_euler_sampler.py`:
- `condition` and `uncondition` are stored by `FlowEuler.__init__`;
- sampling concatenates `[uncondition, condition]` and adds the sequence dimension;
- the latent batch is duplicated for classifier-free guidance;
- the model is called with the prompt embeddings as its `y` argument;
- the two model outputs are split and combined using CFG.

Therefore the sampler-side handoff is present.

### 9.2 MobileDiT embeds text, but the selected blocks discard it

In `Mobiledit.forward`:
- `y = self.y_embedder(y, self.training)` is executed;
- optional `attention_y_norm` and mask processing are executed;
- the resulting `y` is passed to every block in `self.blocks`.

However, in the inspected selected block implementations:
- `SanaBlock_cross.__init__` has its `MultiHeadCrossAttention` construction commented out;
- `SanaBlock_cross.forward` has the call `self.cross_attn(x, y, mask)` commented out;
- `SanaBlock_vanila.__init__` also has cross-attention construction commented out;
- `SanaBlock_vanila.forward` also has the cross-attention call commented out.

The active block computations use self-attention, timestep/flow-score modulation, and the MLP path. They do not read `y` in the active computation.

The inspected model constructor creates 7 `SanaBlock_cross`, then 1 `SanaBlock_vanila`, then 7 `SanaBlock_cross`, then 1 `SanaBlock_vanila`: 16 blocks total. All selected blocks are therefore affected by the same disabled text cross-attention path.

### 9.3 Consequence

For this inspected source implementation, changing prompt embeddings cannot influence the denoiser output through the `y` path, because the embeddings are prepared and passed through but are not consumed by the active blocks. This source-level finding explains why the previous A/B experiment observed identical output for different prompts, assuming that experiment used this same implementation path.

This is stronger than the earlier hypothesis that prompt control was merely unverified. The source-level text-conditioning path is disconnected in the selected MobileDiT blocks.

### 9.4 What remains unverified

- Whether the distributed `hybrid_371.pth` checkpoint was trained with a different source revision or architecture.
- Whether the previous A/B runner used exactly this upstream source snapshot and the official checkpoint.
- Whether any alternate branch/checkpoint adds a trained conditioning path.

The checkpoint is not present in the current Colab session, so its parameter keys cannot currently be audited.

### 9.5 Engineering decision

Do not use the inspected MobileDiT checkpoint as a prompt-controllable I2V engine without further evidence. Do not repair this by merely uncommenting cross-attention: the checkpoint may not contain trained cross-attention parameters. The next model-design task is to identify a genuinely trained lightweight conditioning mechanism or plan teacher-guided training/distillation that connects text and image/motion conditioning.

## 10. Updated status snapshot

| Area | Status |
|---|---|
| FlowEuler passes conditional/unconditional text embeddings to model | Confirmed |
| MobileDiT embeds and forwards text embeddings to blocks | Confirmed |
| Selected 16-block MobileDiT stack consumes text embeddings | **No — active cross-attention path is commented out** |
| Prompt control through this inspected implementation | **Disconnected at source level** |
| `hybrid_371.pth` checkpoint keys audited | Not possible; file absent in current session |
| Previous A/B test explanation | Consistent with source-level disconnection; runner provenance still not fully reconciled |
| Redmi Note 7 inference | Not tested |

**Next action:** stop treating this exact selected MobileDiT implementation as a prompt-controllable baseline. Research candidate lightweight architectures / trained checkpoints with explicit text-to-video conditioning, then compare their mobile deployment requirements before implementation.


## 11. External architecture scan — candidate triage (30 Nov 2026)

This is a research shortlist, not a claim that any candidate runs on Redmi Note 7.

### MobileI2V (HUST)
- Closest match to the target class by stated size: approximately 270M parameters and explicitly designed for mobile I2V.
- The upstream project reports two-step distilled sampling and mobile attention optimizations.
- However, the inspected source snapshot's selected MobileDiT blocks do not consume text embeddings. The discrepancy between the project-level prompt/I2V claims and this source path must be resolved against the released checkpoint, distillation branch, and training implementation before reuse.
- Keep as a reference for mobile attention, temporal compression, and deployment design, not as a validated prompt-controlled baseline.

### SnapGen-V
- Published mobile video-generation result reports a 0.6B model, four denoising steps, and evaluation on iPhone 16 Pro Max.
- Useful reference for step distillation and mobile deployment methodology.
- Not yet established as a compatible I2V model or as runnable on Snapdragon 660 / Android 10. Do not select as the ASTRA baseline without confirming task conditioning, source availability, runtime backend, and target hardware gap.

### MOVD
- Mobile-oriented diffusion inference framework focused on making pretrained video diffusion more efficient on smartphone-grade devices without retraining/pruning/compression.
- Relevant for inference scheduling and memory/compute techniques, but its stated focus is text-to-video. It is not automatically an I2V replacement and target-device compatibility remains unknown.

### Qualcomm MobileWan / Neodragon
- Demonstrate that much larger video models can be deployed on modern Snapdragon-powered devices using recurrence, structured pruning, quantization, and distillation.
- MobileWan describes a 5B-parameter DiT and 480×832, 81-frame output; Neodragon describes a multi-billion-parameter package.
- These are evidence of advanced mobile-video deployment techniques on newer Snapdragon hardware, not evidence of feasibility on Snapdragon 660. Treat as architectural research only, not candidate checkpoints for Redmi Note 7.

### Initial selection
No alternative is selected yet. The next comparison must prioritize:
1. genuine image-conditioned video generation;
2. explicit, trained prompt-to-motion conditioning;
3. publicly inspectable weights and inference code;
4. deployable operator set / runtime for Android Adreno;
5. realistic peak RAM and storage budget for a 4 GB device;
6. measured target-device latency, not extrapolated flagship-phone claims.


## 12. MobileI2V `distillation` branch audit — 30 Nov 2026

Upstream branch: `hustvl/MobileI2V:distillation`  
Exact branch HEAD inspected: `884f40a9c58338ad36299b9a4ef625392c2bd994`  
Branch commit parent: `c0047b7cd40b46c584a31e9ae76f06dfd11e98cb`  
Inspected files include:
- `diffusion/model/nets/mobiledit.py`
- `configs/mobilei2v_config/MobileI2V_300M_img512_3.yaml`
- `train_scripts/train_i2v_distill.sh`
- `train_scripts/add_train_video.py`
- `diffusion/model/addistill/loss.py`
- `README.md`

### 12.1 Does the distillation branch restore prompt conditioning?

**No — not in the selected MobileDiT block stack at this branch HEAD.**

The branch's `mobiledit.py` does contain a generic `SanaBlock` whose constructor creates `MultiHeadCrossAttention` and whose forward path calls it using `x`, `y`, and `mask`. However, the `Mobiledit` constructor does not build its 16-layer stack from this generic class.

Instead, the active stack is assembled from:
- 7 `SanaBlock_cross` blocks;
- 1 `SanaBlock_vanila` block;
- 7 more `SanaBlock_cross` blocks;
- 1 more `SanaBlock_vanila` block.

In the branch versions of both selected block classes:
- cross-attention module construction is commented out;
- the forward call to `self.cross_attn(x, y, mask)` is commented out.

`Mobiledit.forward` still computes `y = self.y_embedder(...)`, normalizes/masks it, and passes it to each block. But the selected blocks' active calculations do not consume `y`. Their active paths use timestep and flow-score modulation, self-attention, and MLP operations.

The branch config selects the same factory `Mobiledit_300M_P1_D16`, so the unused generic `SanaBlock` does not fix the selected model.

### 12.2 What the distillation branch actually adds

The branch adds a training pipeline, not a ready-to-run alternate inference model:
- `train_scripts/train_i2v_distill.sh` launches `train_scripts/add_train_video.py`;
- the training loop calls `train_diffusion.addistilling_losses(model, teacher_model, dmd_model, discriminator, ... y=y ...)`;
- the GAN loss helper also passes `y` into the student/teacher backbone calls;
- the branch adds discriminator and DMD-related training components and saves separate student, discriminator, and DMD checkpoints during training.

This means the text embeddings are supplied to the distillation training calls, but the student MobileDiT's selected blocks still do not use them in their active forward path. Supplying `y` to the loss/training wrapper is not equivalent to a trained text-conditioning path in the denoiser.

### 12.3 Branch configuration and checkpoint relationship

The branch's `MobileI2V_300M_img512_3.yaml` selects:
- `Mobiledit_300M_P1_D16`;
- Qwen2-0.5B, caption channels 896, max length 300;
- `attn_type: linear`, `ffn_type: glumbconv`, `mlp_ratio: 2.5`;
- `load_from: ./model/hybrid_371.pth`;
- `teacher_model_path: ./model/hybrid_371.pth`;
- `dmd_model_path: ./model/hybrid_371.pth`.

The branch README instructs the user to download the video VAE and Qwen2-0.5B, update model paths, and run the distillation training script. The repository tree at this branch HEAD does not include a released trained distillation checkpoint. Thus the branch is training code that initializes from the `hybrid_371.pth` base checkpoint; it does not provide evidence of a separately released, corrected prompt-conditioned model.

The upstream README on `main` documents `hybrid_371.pth` as the inference checkpoint. The Hugging Face model repository exposes a file with that name (about 1.07 GB repository file listing), but the weights were not downloaded or parsed during this source audit, so checkpoint tensor keys and trained cross-attention weights remain unverified.

### 12.4 Repository history caveat

The GitHub compare API reports no common ancestor between the inspected `main` commit `0063740743d06a60796242e650d7df8ba0a1b920` and distillation HEAD `884f40a9c58338ad36299b9a4ef625392c2bd994`. Treat this as separate source snapshots and compare the actual relevant files, not as a normal linear branch diff. The finding above is based on direct inspection of the distillation branch files at its exact HEAD.

### 12.5 Engineering conclusion

The distillation branch does **not** resolve the prompt-conditioning disconnection in its selected MobileDiT stack. It contributes an adversarial / DMD-style distillation training route, but its student forward path still has no active text cross-attention in the selected blocks.

Do not switch ASTRA to this branch expecting prompt-controlled motion. Do not uncomment cross-attention and reuse the checkpoint without proving that the relevant weights were trained. Keep MobileI2V as a useful mobile-architecture reference only; it is not currently a verified prompt-controllable baseline for ASTRA.

### 12.6 Next investigation

1. Audit the published `hybrid_371.pth` checkpoint's state-dict keys against the active model's modules (without downloading into Colab unless necessary).
2. Inspect the paper/project's claimed conditioning mechanism and determine whether flow-score is the intended motion control while text is only used during training or through another checkpoint-specific path.
3. Search for a genuinely prompt-conditioned I2V model with public weights and a realistic path to Android/Adreno deployment.
4. Keep the Redmi Note 7 hardware feasibility as a separate gate; none of these source findings demonstrate that a 270M model will fit or run acceptably on Snapdragon 660.


## 13. Published `hybrid_371.pth` provenance audit — 30 Nov 2026

### 13.1 Published artifact metadata

The official Hugging Face repository `hustvl/MobileI2V` contains `hybrid_371.pth`.
- Listed file size: 1,074,370,038 bytes (about 1.07 GB).
- Git LFS object SHA-256: `bc6a545302b342b87d83a4d78e9b74d47ca59fbf908fd8e13d9ecedbe1a37f2d`.
- Hugging Face repository commit that uploaded the file: `290b2d0dfa93c65388b93e3f7591d7328b335e65`.

The metadata establishes the identity and size of the published artifact, not its PyTorch state-dict contents.

### 13.2 Author statement about checkpoint quality

In the upstream GitHub issue “Release MobileI2V on Hugging Face” (#1), an author of MobileI2V stated on 25 May 2026:

> “we have currently uploaded a suboptimal checkpoint to Hugging Face. Due to certain reasons, this is the only version of the weights we are able to open-source. Utilizing this checkpoint can accelerate model training.”

This is direct author-provided provenance. The publicly available `hybrid_371.pth` should therefore be treated as a suboptimal / training-use checkpoint, not automatically as the final production inference checkpoint represented by the project demos and performance claims.

### 13.3 Can the checkpoint resolve the missing conditioning path?

Not yet proven. The checkpoint file itself was not downloaded or deserialized in this audit, so no tensor-key inventory or tensor-shape comparison is available. The LFS object hash cannot reveal module names or trained attention weights.

Combined with the source audit:
- the selected MobileDiT stack in both inspected source snapshots does not execute its text cross-attention path;
- the distillation config initializes student, teacher, and DMD model paths from `hybrid_371.pth`;
- the publicly released checkpoint is explicitly described by its author as suboptimal and useful for accelerating training.

The safest conclusion is that this artifact is not validated as a final prompt-conditioned inference checkpoint. It cannot be used to disprove the source-level conditioning finding without inspecting its actual keys and reconciling them with the exact model implementation used to create the demos.

### 13.4 Evidence boundary

Confirmed:
- artifact exists in the official Hugging Face repository;
- exact LFS SHA-256 and size are published;
- author calls the released checkpoint suboptimal and says it can accelerate model training.

Not confirmed:
- exact state-dict key names and shapes;
- whether the file contains trained cross-attention tensors;
- whether the public checkpoint reproduces the official mobile demo;
- whether it is prompt-sensitive under the official inference command.

### 13.5 Decision and next step

Do not download the 1.07 GB checkpoint merely to repeat setup work. First determine whether a metadata-only or ranged inspection is feasible and safe for this PyTorch pickle artifact. If full deserialization is required, perform one bounded checkpoint audit in a controlled environment, inventory keys/shapes only, and do not execute arbitrary pickle payloads from an untrusted source.

Until that audit is completed, mark `hybrid_371.pth` as **public, author-described suboptimal training checkpoint; prompt-conditioned inference suitability unverified**. Do not use it as a validated ASTRA baseline.


## 12. Candidate audit — Android MobileI2V Console and Drishya Tiny (30 Nov 2026)

### 12.1 MobileI2VConsole (community Android/ONNX project)

Repository: https://github.com/himadriHK/MobileI2VConsole
Inspected revision: `c4d10f8a8bd6cf71ff7f7e6d27ea841c6af9297b`.

The repository is a useful Android app/ONNX deployment experiment, but its current implementation is **not a validated prompt-controlled I2V engine**. Source inspection found several blocking defects:

1. `EncodeTextPromptAsync` converts UTF-8 prompt bytes directly into token IDs and uses byte values as token IDs. It does not run the MobileI2V/Qwen tokenizer. This is not valid Qwen tokenization.
2. `RunUnetDenoisingAsync` accepts `textEmbeddings` but does not pass them to the ONNX UNet session. The actual session input list contains only `latent` and `timestep`. The prompt therefore does not reach the denoiser in this implementation.
3. The code takes a single image latent, repeats/tile-copies its channels to 128, then copies that same latent into all 17 temporal frame slots. This is not the official MobileI2V image/video latent preparation path and does not establish a valid temporally-noisy starting latent.
4. Its documented testing inventory reports only 17 unit tests and explicitly no integration, E2E, UI, or full ONNX inference tests. No actual Snapdragon 660 / Redmi Note 7 benchmark was found in the inspected docs.
5. The README advertises ~2 GB RAM recommended and ~2.5 GB model storage; model sizes listed include Qwen2 encoder ~900 MB and UNet ~540 MB. Those figures do not establish safe peak RAM on a 4 GB Android device.
6. The source attempts NNAPI via `AppendExecutionProvider_Nnapi`, with fallback to CPU. This is not evidence that Adreno 512 receives useful GPU acceleration; NNAPI delegate coverage/performance must be measured on the target device.

Decision: do not fork/adopt this project as a working ASTRA engine. It may be useful only as a UI, model-download, ONNX-session, and MediaCodec reference after independent fixes. Its public README claims are contradicted by the inspected inference implementation on prompt handoff/tokenization and temporal latent preparation.

### 12.2 Drishya Tiny

Repository: https://github.com/udgamlabs/drishya-tiny
Inspected README on 30 Nov 2026.

Positive technical points:
- 211.92M-parameter VideoDiT generator trained from random initialization.
- Explicit cross-attention to Flan-T5 text embeddings in each block.
- I2V uses first-frame latent replacement and preserves the given first frame.
- The repository reports an image-to-video evaluation and a 256×256, 17-frame, ~2-second output path.
- CPU, CUDA, and Apple Silicon are listed as supported inference targets; ONNX/browser work is also present.

Blocking constraints for ASTRA:
- Full I2V inference system is reported at approximately 1.03B parameters once the frozen Wan2.2 VAE encoder/decoder and Flan-T5-Base encoder are included.
- The published weights are licensed separately under **CC BY-NC 4.0** (non-commercial); this is not suitable as-is for ASTRA's intended commercial/product direction.
- The default MP4 writer adds a visible AI-generated mark; the README says `mark=False` is for research use only.
- No Android/ONNX Runtime/Adreno 512 deployment or 4GB peak-RAM result is established by the inspected README.
- The repository reports its own benchmark/evaluation numbers, not a certified external leaderboard entry.

Decision: retain Drishya Tiny as a useful architecture/training reference for explicit prompt conditioning and first-frame preservation, but reject its current weights for ASTRA product use due to the non-commercial license, and do not assume its full pipeline fits Redmi Note 7.

### 12.3 Updated candidate decisions

| Candidate | Prompt path | Image path | Mobile evidence | ASTRA decision |
|---|---|---|---|---|
| HUST MobileI2V selected source/checkpoint path | Selected blocks inspected do not consume text embeddings | Genuine I2V path in project | Mobile claims, target hardware unverified | Architecture reference only pending checkpoint/source reconciliation |
| MobileI2VConsole | Broken in inspected app code: raw-byte pseudo-tokenizer; embeddings not passed to UNet | Current code tiles one image latent into every frame slot | Android app/ONNX attempt; no target-device benchmark; NNAPI/CPU fallback | Do not adopt as engine; limited app/runtime reference only |
| Drishya Tiny | Explicit trained cross-attention in described generator | First-frame latent replacement | CPU/Apple Silicon claims; no Android/Adreno evidence | Research reference only; CC BY-NC 4.0 weights block commercial use |

### 12.4 Next research gate

Prioritize a model whose released inference code proves all three at once:
1. prompt tokens are produced by the correct tokenizer and passed into trained conditioning layers;
2. the source image is encoded and injected through a documented I2V mechanism;
3. the full deployable model stack, including text encoder and VAE, has a permissive commercial license and a plausible low-memory runtime path.

Do not use MobileI2VConsole's prompt or runtime claims as validation. Do not spend another Colab setup cycle on it. Continue static source/license/weight inspection first.


## 13. Proposed generation strategy — ASTRA CONTINUOUS I2V (30 Nov 2026)

User proposed splitting one 3-second generation into three sequential 1-second stages, where each stage continues the previous one. This is accepted as a promising engineering direction for reducing peak working-set size, subject to model support and on-device measurements.

### 13.1 Core design

Do not generate three independent clips and concatenate them. Implement a stateful, autoregressive/chunked continuation pipeline:

1. **START (0–1 s):** source image + global prompt + initial motion instruction. Generate the first temporal chunk.
2. **CONTINUE (1–2 s):** condition on a multi-frame tail from the accepted previous chunk, the persistent scene identity/reference, and a continuation instruction. Generate only the next chunk.
3. **FINISH (2–3 s):** same handoff, with a completion instruction; preserve motion direction and resolve the action naturally.
4. **ASSEMBLE:** remove intentional overlap duplicates, validate boundaries, encode a single MP4; optional RIFE/optical-flow interpolation only after genuine neural frames exist.

### 13.2 Handoff state

Each chunk should return:
- generated frames / latents;
- a multi-frame temporal context window (not only one last still);
- persistent source-image identity/reference embedding;
- scene/camera metadata where available;
- motion state: action already performed, direction, approximate velocity/pose trend;
- global prompt plus stage-specific continuation text;
- seed and model/sampler metadata for reproducibility.

The next chunk receives the tail window and scene state. A single final frame can preserve appearance but loses velocity/direction information; multi-frame context is preferred where the selected model natively supports it.

### 13.3 Initial low-memory experiment target (proposal, not benchmark)

For a 3-second output at 12 FPS:
- target 36 unique output frames;
- prototype chunks may use 16 frames each with 4-frame overlap: chunk 1 contributes frames 0–15, chunk 2 reuses 12–15 as context and contributes 16–27, chunk 3 reuses 24–27 and contributes 28–39; trim/plan exact timeline to 36 output frames in the scheduler.
- Prefer model-native chunk lengths and VAE temporal alignment over forcing an arbitrary frame count.
- If the model natively produces 17 frames, adapt chunk duration/context to its trained temporal window rather than assuming the illustrative 16-frame schedule is valid.
- After a stable 12 FPS neural master is generated, optional interpolation to 24 FPS can be tested. Interpolation must not be represented as additional neural generation.

This is an experiment target only. Sequential chunks can lower peak memory if model weights/sessions remain resident and each chunk's activations are released; they do not necessarily reduce total compute or total latency, and repeated model loading can make performance worse.

### 13.4 Critical model capability gate

A generic image-to-video model is not automatically a continuation model. The chosen model/runtime must support at least one validated handoff:
- native multi-frame context conditioning / video continuation; or
- a trained temporal-conditioning mechanism that accepts previous generated frames/latents.

Naively taking the final frame of a clip and feeding it as a new I2V source may reset motion, change appearance, or create a cut. Prompt wording alone cannot guarantee continuity if the model has no learned continuation path.

Research evidence:
- Progressive autoregressive video diffusion uses chunked frames and overlapped conditioning to reduce chunk discontinuity and temporal drift (CVPRW 2025 paper; https://openaccess.thecvf.com/content/CVPR2025W/CVEU/papers/Xie_Progressive_Autoregressive_Video_Diffusion_Models_CVPRW_2025_paper.pdf).
- Multi-frame context handoff (rather than one still) is documented in practical Wan I2V continuation guidance; a single frame can reset motion because it carries no velocity (https://github.com/lpalbou/mlx-gen/blob/main/docs/wan-video.md). This is architecture guidance, not a Redmi-compatible candidate.
- Autoregressive video generation research describes temporal chunk prediction as a way to preserve longer-range dynamics (https://github.com/TencentARC/Looking-Ahead).

### 13.5 ASTRA implementation outline

Introduce a model-agnostic `ContinuousI2VController` above the model adapter:

```text
User image + global prompt
          |
          v
SceneAnchor (identity/reference + global constraints)
          |
          v
Chunk 1: START ----> accepted frames + temporal tail + MotionState
                                      |
                                      v
Chunk 2: CONTINUE -> accepted frames + temporal tail + MotionState
                                      |
                                      v
Chunk 3: FINISH ---> accepted frames
          |
          v
OverlapResolver -> BoundaryValidator -> FPS/Interpolation -> MP4
```

The controller owns state, chunk scheduling, cancellation/retry, frame accounting, and assembly. The model adapter owns exact tensor formats, tokenizer, VAE alignment, context injection, and sampler details. Never fake continuation by merely repeating pixels or copying one image latent across time.

### 13.6 Validation gates

For every chunk boundary, test:
- identity/appearance similarity against source and preceding chunk;
- optical/pose motion direction continuity;
- no frozen/reversed/repeated action;
- seam flicker and camera/scene stability;
- prompt compliance for each stage;
- peak RAM, model load time, per-chunk latency, thermal behavior on the actual Redmi Note 7.

A failed chunk should be regenerated from the last accepted context, not force a full three-second restart. Keep the last accepted chunk and state for recovery.

### 13.7 Decision

Adopt **ASTRA CONTINUOUS I2V** as the proposed generation architecture and primary research direction. Do not yet select a model or claim that this will run on Snapdragon 660. Next candidate screening must explicitly include native video continuation / multi-frame context support, not only single-image I2V. Keep the existing MobileI2V findings unchanged; chunking does not repair its disconnected prompt path.


## 14. Autoregressive I2V candidate audit — VideoMAR and TI2V-Zero (30 Nov 2026)

### 14.1 Ming-VideoMAR / VideoMAR

Repositories and references:
- Official implementation: https://github.com/inclusionAI/Ming-VideoMAR
- Model repository: https://huggingface.co/inclusionAI/Ming-VideoMAR
- NeurIPS 2025 paper: https://arxiv.org/abs/2506.14168

What is promising:
- The model is explicitly image-to-video and autoregressive.
- It composes video temporally frame-by-frame using continuous tokens and spatial masked generation.
- The authors describe temporal KV caching and a progressive temperature strategy to reduce accumulation error.
- Official inference example explicitly enables `--i2v` and `--cond_frame 1`.
- This is a much closer conceptual match to ASTRA CONTINUOUS I2V than a generic single-image I2V model: its temporal generation is native to the architecture, rather than requiring ASTRA to fake continuation by repeatedly restarting a still-image generator.

Hard blockers for Redmi Note 7:
- Official Stage 2 inference example uses 480×768, 49 frames, 100 sampling steps, 64 iterations, Cosmos CV8x16x16 VAE, and Qwen2-VL-1.5B text model.
- Stage 1 is listed as 25×256×256, but the README still requires the Qwen2-VL-1.5B text model and Cosmos VAE; low resolution alone does not establish a small complete runtime.
- The Hugging Face model repository lists two checkpoint files, each approximately 22.3 GB (Stage 1 and Stage 2). These are far beyond the target phone's storage and memory budget in their published form.
- The README says the training data reader is tailored to the authors' internal OSS filesystem and must be replaced for custom training; this is a reproducibility limitation, not a direct inference blocker.
- No Android, ONNX Runtime, Adreno 512, Snapdragon 660, or 4 GB peak-RAM benchmark is established by the inspected official materials.
- A permissive commercial license was not established from the inspected README/repository root; no root LICENSE or LICENSE.md was present at the inspected path. Treat licensing as unresolved and do not reuse weights/code commercially until verified.

Decision:
- **Reject the released Ming-VideoMAR checkpoints as a direct Redmi deployment candidate.**
- **Keep VideoMAR's architecture as a high-value design reference** for temporal causality, temporal KV cache, frame-wise autoregression, and accumulation-error control.
- A much smaller distilled/student variant could be worth investigating only if the authors provide one or ASTRA trains its own compact model with compatible rights. Do not assume quantization alone can turn the published 22.3 GB checkpoints into a viable 4 GB phone model.

### 14.2 TI2V-Zero

References:
- Official implementation: https://github.com/merlresearch/TI2V-Zero
- CVPR 2024 paper: https://arxiv.org/abs/2404.16306
- MERL research page: https://www.merl.com/research/downloads/TI2V-Zero

What it contributes:
- A zero-shot method to condition a pretrained text-to-video diffusion model on a source image, without training new modules.
- Uses a repeat-and-slide strategy, DDPM inversion for newly synthesized frames, and resampling to preserve visual detail.
- Its autoregressive procedure can extend generation over longer videos and can use multiple images for infilling/prediction.
- The paper explicitly describes frame-by-frame generation conditioned on a starting image and text.

Blockers:
- The official implementation downloads the pretrained ModelScope DAMO text-to-video synthesis model. TI2V-Zero is a conditioning method around that pretrained T2V backbone, not a compact standalone checkpoint.
- The implementation repository is AGPL-3.0-or-later. The pretrained ModelScope checkpoint has its own separate model/license terms that must be checked independently.
- The method requires repeated diffusion/inversion/resampling operations; no evidence was found for Android, Adreno 512, Snapdragon 660, or 4 GB peak memory.
- The paper's example videos are 16 frames at 256×256, but that output shape is not evidence of a small backbone or mobile feasibility.

Decision:
- Do not select TI2V-Zero as the Redmi engine. Retain repeat-and-slide, inversion, and resampling as research concepts only if a much smaller compatible backbone is found.

### 14.3 Candidate comparison update

| Candidate | Native temporal continuation | Prompt conditioning evidence | Published deployment footprint | Redmi decision |
|---|---|---|---|---|
| Ming-VideoMAR | Yes, autoregressive frame-wise generation and temporal KV cache | I2V inference stack includes Qwen2-VL-1.5B; inspect implementation further before claiming exact prompt path semantics | Two published checkpoints ~22.3 GB each; Cosmos VAE + Qwen2-VL-1.5B; 49 frames / 480×768 / 100 steps in Stage 2 example | Architecture reference only; released weights unsuitable |
| TI2V-Zero + ModelScope T2V | Yes, repeat-and-slide autoregressive frame synthesis | Text-conditioned pretrained T2V backbone + source-image conditioning | Full ModelScope T2V backbone; repeated diffusion/inversion; no mobile benchmark | Method reference only; backbone unsuitable absent a compact replacement |
| MobileI2V | Project targets mobile I2V | Selected inspected block stack discards text embeddings | ~270M MobileDiT plus Qwen2-0.5B and video VAE | Not selected; prompt path disconnected in inspected source |
| Drishya Tiny | First-frame-conditioned video generator; continuation not established as a streaming handoff API | Explicit trained cross-attention in described generator | Full stack ~1.03B parameters; CC BY-NC 4.0 weights | Research reference only; license/runtime blockers |

### 14.4 Engineering direction after this scan

No released candidate found in this scan satisfies all required constraints simultaneously:
1. compact complete stack (generator + text encoder + image/video VAE);
2. trained prompt-to-motion path;
3. genuine source-image conditioning;
4. native multi-frame continuation or a validated temporal handoff;
5. permissive commercial rights;
6. plausible Android/Adreno 512 execution and peak memory for a 4 GB device.

The strongest new result is architectural, not a ready checkpoint: VideoMAR confirms that native temporal autoregression with a temporal KV cache is a viable research direction, but its public weights are vastly too large for the target. TI2V-Zero confirms another continuation strategy, but it inherits the cost of its pretrained T2V backbone.

**Next action:** stop searching for a ready-made 1B+ model as if it can be squeezed onto this phone. Investigate a genuinely compact student architecture trained/distilled for 256×256 or lower, with (a) a small text encoder or cached text embeddings, (b) a compact image encoder, (c) a temporal autoregressive generator with explicit prompt cross-attention, and (d) native multi-frame context. Keep the full training/teacher process off-device; only the compact student inference stack would ship in ASTRA. First inspect whether VideoMAR exposes a separable compact generator and whether its model/license permits architectural adaptation; if not, use its published design principles rather than its weights.


## 15. Ming-VideoMAR source-level architecture inspection — 30 Nov 2026

Inspected official repository `inclusionAI/Ming-VideoMAR` at the current `main` tree. Relevant files:
- `models/videomar_rope.py`
- `stepvideo/modules/blocks.py`
- `stepvideo/modules/attentions.py`
- `models/diffloss.py`
- `models/tools.py`
- `main_videomar.py`
- `engine_videomar.py`

### 15.1 Confirmed: prompt embeddings reach trained cross-attention

The source has a real text-conditioning path:
1. `models/tools.py::encode_prompts` uses the provided tokenizer and text model to produce contextual token embeddings (up to 300 tokens).
2. `MAR.sample_tokens` projects text embeddings through `context_embed`.
3. `MAR.forward_mae_cross` passes those embeddings into every decoder block.
4. Each `StepVideoTransformerBlock` constructs `attn2 = CrossAttention(...)` and calls it with the video token sequence as queries and text embeddings as keys/values.
5. The cross-attention has learned query/key/value/output projections.

This differs materially from the inspected MobileI2V source: VideoMAR's active decoder blocks do consume text. Its prompt path is structurally present in both training and inference. This is source-level evidence, not a fresh prompt-sensitivity benchmark.

### 15.2 Confirmed: native autoregressive temporal cache

In `MAR.sample_tokens`:
- the model pre-fills conditioning-frame tokens;
- each subsequent latent video frame is generated in sequence;
- decoder self-attention enables `cache_kv` and toggles `cache_kv_more`;
- `SelfAttention.forward` appends new K/V tensors to the stored cache;
- the next frame therefore attends to previously accepted frame tokens.

This is a genuine native temporal continuation mechanism. It is not repeated single-image I2V generation and not a post-hoc optical-flow trick.

Important distinction: the implementation's temporal autoregression operates over VAE temporal latent frames, not directly over every output RGB frame. With the documented temporal VAE stride 8 and 49 RGB frames, the model's latent temporal length is 49 // 8 + 1 = 7. The VAE decodes the temporal latent sequence back to the full video frame sequence.

### 15.3 Image conditioning and frame preservation

The inference path encodes the source image/video through the Cosmos causal video tokenizer. In `sample_tokens`, the conditioning latent tokens are copied into the beginning of `tokens_video`; the remaining temporal latent frames are generated autoregressively. The documented command uses `--i2v --cond_frame 1`.

Thus the first latent frame is preserved as a conditioning prefix in the autoregressive token sequence. Exact pixel-level preservation after VAE decode is not guaranteed by this code path alone; the input is preserved in latent form and then passed through VAE decoding.

### 15.4 Actual model scale — correction to the earlier checkpoint-size interpretation

The official model factory in `models/videomar_rope.py::videomar` instantiates:
- decoder width 1536;
- decoder depth 36;
- 24 attention heads;
- 64 dimensions per head;
- 36 `StepVideoTransformerBlock` decoder layers;
- a feed-forward inner dimension of 4× hidden width by default;
- both self-attention and text cross-attention in every block.

A rough structural parameter estimate for each decoder block, ignoring norms and small biases:
- self-attention QKV + output: 4 × d²;
- text cross-attention Q + KV + output: 4 × d²;
- feed-forward expansion and projection (4d): 8 × d²;
- total: approximately 16 × d² per block.

For d=1536 and 36 blocks this is approximately **1.36 billion parameters in the decoder blocks alone**. This is a source-derived estimate, not an exact parameter count from a loaded checkpoint. Text projection, embeddings, diffusion heads and other components add further parameters.

**Correction:** the 22.3 GB Hugging Face file size is the size of the published training checkpoint artifact, not necessarily the size of the inference-only model weights. The training code loads checkpoint fields `model`, `model_ema`, and may also include optimizer/scaler state. Therefore do not equate the 22.3 GB file directly with deployed model size. The architecture itself is nevertheless already far too large for a 4 GB phone before accounting for VAE, text encoder, KV cache, activations, Android OS, and runtime overhead.

### 15.5 KV-cache memory implications

For the documented Stage 2 dimensions:
- RGB resolution 480×768;
- spatial VAE stride 16 → 30×48 = 1440 spatial tokens per latent frame;
- temporal VAE stride 8 with 49 RGB frames → 7 latent temporal frames;
- 36 decoder layers, 24 heads, head dimension 64;
- inference duplicates the batch for conditional/unconditional guidance.

The full temporal token sequence is 1440 × 7 = 10,080 tokens. The attention implementation stores K and V per layer. At this width and sequence length, the KV cache alone can be substantial; exact peak memory depends on dtype, cache growth, batch, and execution details. This reinforces that merely reducing diffusion iterations would not solve the phone's memory bottleneck.

### 15.6 What can be reused as ASTRA design principles

Keep:
- causal frame-wise latent generation;
- explicit text cross-attention in every temporal block or another trained prompt-conditioning path;
- K/V cache append for accepted temporal context;
- source-image latent prefix;
- progressive generation with a bounded context window;
- a separate small per-token latent refinement head (VideoMAR's `DiffLoss` is an MLP conditioned by decoder features).

Do not copy unchanged:
- 1536-wide, 36-layer decoder;
- full 24-head attention stack;
- Qwen2-VL-1.5B text encoder;
- Cosmos video VAE without a measured mobile implementation;
- CUDA-specific assumptions (the source contains direct `.cuda()` calls and uses CUDA autocast/synchronization);
- the full 10,080-token Stage 2 cache.

### 15.7 ASTRA compact student proposal

The promising path is not to prune the public checkpoint blindly. It is to train a purpose-built compact student that preserves the *functional pattern*:
1. **Text path:** a compact tokenizer/encoder or precomputed prompt embeddings, with a trained cross-attention projection into the student width. Prompt embeddings must be consumed by the active denoiser.
2. **Image path:** a small image encoder / first-frame latent prefix with a compact spatial-temporal tokenizer.
3. **Temporal core:** a much narrower and shallower causal transformer with explicit K/V cache and a bounded temporal context window.
4. **Frame refinement:** a small conditional latent diffusion/flow head, or a compact direct latent predictor, trained to create new frame latents rather than copy/warp pixels.
5. **Decoder:** a mobile-validated compact video decoder, or a small image decoder applied to generated frame latents.
6. **Training:** distill from a capable teacher on external GPU infrastructure; ship only the compact student, tokenizer/decoder and runtime on device.

Initial research dimensions to evaluate (not selected or benchmarked): hidden width 256–512, 6–12 temporal blocks, 4–8 heads, 128–256 square output, 4–8 latent temporal steps per chunk, context window of 2–4 previous latent frames. These are design search ranges, not claims of sufficient quality or Redmi performance. The text encoder and VAE are part of the budget and must be included in all measurements.

### 15.8 Engineering decision

VideoMAR is now confirmed as a strong **architecture reference** for ASTRA CONTINUOUS I2V:
- prompt conditioning: source-confirmed;
- source-image latent prefix: source-confirmed;
- autoregressive latent-frame continuation: source-confirmed;
- temporal K/V caching: source-confirmed;
- Redmi Note 7 feasibility: not established and structurally implausible for the published 1.36B+ decoder.

Next step: create an explicit compact-student specification and a parameter/RAM budget that includes text encoder, image/video tokenizer, temporal KV cache, activations, and Android runtime. Do not download the 22.3 GB checkpoint or restart Colab just to inspect its state dict; source inspection has already established the key architectural pattern and the current model-size blocker.


## 16. Android runtime/backend investigation — 30 Nov 2026

### 16.1 Silicon capabilities are not proof of firmware acceleration

The Qualcomm Snapdragon 660 product brief lists Adreno 512 GPU; OpenGL ES 3.2, OpenCL 2.0 full, Vulkan; and Hexagon 680 DSP with Hexagon Vector eXtensions and Snapdragon Neural Processing Engine SDK support. These are platform-level capabilities. They do not establish which OpenCL, Vulkan, NNAPI, or Hexagon drivers are present and usable in the specific Redmi Note 7 firmware.

### 16.2 NNAPI on Android 10

Android's NNAPI is available on Android 8.1+; Android 10 adds APIs to enumerate and select available execution devices and inspect driver identity/version. The exact Redmi device list must be queried. A Qualcomm DSP/GPU accelerator must not be assumed to exist merely because the SoC includes those units.

NNAPI can fall back to CPU for unsupported/failed operations depending on compilation path. A successful NNAPI call is not sufficient evidence of DSP/GPU execution. Record device identity, compilation behavior, partitioning and measured latency.

### 16.3 TFLite GPU delegate: promising but operator-limited

The official TensorFlow Lite GPU delegate documentation lists common convolution, fully-connected, pooling, elementwise, softmax, reshape and transpose operations. It warns that unsupported operations may split execution between GPU and CPU and synchronization overhead can make the split slower than CPU-only execution.

This is important for ASTRA's temporal Transformer: a general attention graph also needs matrix multiplication/batched matrix multiplication, normalization, gather/slicing and causal-mask operations. The published GPU op list does not establish full coverage of this stack. A small end-to-end operator coverage test is mandatory before committing the student architecture to TFLite GPU.

The delegate supports Android GPU execution through OpenCL or OpenGL ES backends. Snapdragon 660's documented API capabilities make this worth probing, but actual Redmi driver/delegate compatibility is unverified.

### 16.4 Hexagon 680

The Snapdragon 660 product brief confirms Hexagon 680 hardware and Qualcomm neural SDK positioning. Historical mobile inference material describes INT8 acceleration on Hexagon DSPs for Snapdragon 660-class devices, but this does not establish a compatible runtime/driver on the user's exact firmware. Treat Hexagon as conditional until NNAPI inventory or a compatible Qualcomm runtime proves availability.

### 16.5 Backend decision

No backend is selected yet. Investigation order:
1. CPU correctness/performance baseline;
2. TFLite GPU delegate creation and operator partition coverage (OpenCL first, OpenGL fallback);
3. NNAPI device discovery and a tiny INT8 graph on each exposed accelerator;
4. Qualcomm/Hexagon SDK only if exact driver/runtime compatibility is verified;
5. Vulkan custom compute only if standard paths leave a material operator gap.

The student architecture must be co-designed with measured backend coverage. Keep attention and text cross-attention genuinely trained and active; use fused/custom kernels only where profiling justifies the engineering cost.

### 16.6 Device test gate

Collect from the Redmi Note 7:
- build fingerprint, API level, ABI and hardware identifiers;
- EGL renderer/version and OpenCL platform/device/version;
- NNAPI device name/type/version;
- available RAM and baseline process PSS/RSS;
- TFLite delegate creation status and delegated/CPU node counts;
- warm and repeated CPU/GPU/NNAPI microbenchmarks, output correctness and thermal behavior.

No Adreno, Hexagon, NNAPI or TFLite acceleration claim is allowed until the actual Redmi device reports the backend and a benchmark confirms execution.

Reference documentation:
- Qualcomm Snapdragon 660 product brief: https://www.qualcomm.com/content/dam/qcomm-martech/dm-assets/documents/snapdragon_product_brief_660_1.pdf
- Android NNAPI: https://developer.android.com/ndk/guides/neuralnetworks
- Android NNAPI device discovery: https://source.android.com/docs/core/interaction/neural-networks/device-discovery
- TensorFlow Lite GPU delegate operations and fallback: https://android.googlesource.com/platform/external/tensorflow/+/upstream-master/tensorflow/lite/g3doc/performance/gpu.md
- TensorFlow Lite GPU advanced/backend requirements: https://android.googlesource.com/platform/external/tensorflow/+/refs/heads/master/tensorflow/lite/g3doc/performance/gpu_advanced.md


## 17. TFLite operator profiling plan — 1 Dec 2026

### Device evidence (Redmi Note 7 / Android 10 / Adreno 512)
- MobileNet V1 1.0 224 quantized, TFLite 2.14.0.
- CPU average: 77.173 ms; GPU delegate average: 26.571 ms; measured ratio: 2.90x.
- Full output comparison: 1001 UINT8 elements; max absolute difference 14; mean absolute difference 0.03097; 12 elements changed.
- CPU Top-5 indices: [557, 795, 783, 447, 47]; GPU Top-5: [795, 557, 783, 447, 589]. First four classes overlap, order differs; fifth differs.
- GPU delegate attached and inference returned. This does not disclose how many original graph ops were delegated.

### Supported profiling route
TensorFlow Lite's official `benchmark_model` tool supports:
- `--enable_op_profiling=true` for per-operator timing;
- `--use_gpu=true` for GPU delegate;
- `--op_profiling_output_mode=csv` and `--op_profiling_output_file=...` for structured export;
- `--print_preinvoke_state=true` / `--print_postinvoke_state=true` for interpreter tensor/runtime state;
- `--report_peak_memory_footprint=true` for sampled peak memory (with measurement overhead).

Official Android build instructions use Bazel target `tensorflow/lite/tools/benchmark:benchmark_model` with `--config=android_arm64`. The documented workflow pushes the binary and model to `/data/local/tmp`, then runs it with GPU and profiling flags. The official tool can show operator-level timing and delegate partitions; a delegate partition is not the same as a count of every internal GPU kernel.

### Next controlled experiment
1. Obtain/build a benchmark_model binary compatible with the runtime version used for the test (prefer TFLite 2.14.0 to match the app; record exact source revision and binary hash).
2. Run CPU baseline and GPU delegate separately on the same MobileNet model and deterministic input settings.
3. Enable operator profiling; export CSV; retain stdout/stderr and exact command line.
4. Run GPU backend default, then force OpenCL and OpenGL separately if supported; do not infer backend from SoC alone.
5. Record delegated partition nodes, CPU fallback ops, per-op timing, total latency, memory and errors. If the profiler only reports opaque delegate nodes, mark internal GPU op coverage as unavailable rather than estimating it.
6. Compare the profiler tool's timing with the in-app foreground benchmark; tool/process scheduling may differ.

### Evidence and caveats
- Official TFLite benchmark README documents per-op profiling and Android ARM64 build/run instructions.
- The in-app Java Interpreter API used in the current probe does not expose the delegated node execution plan. Do not fabricate an operator count from Java timings or delegate creation success.
- The official nightly Android benchmark APK is not assumed to match TFLite 2.14.0; use only after verifying version/compatibility, or build a pinned 2.14.0 binary.

### Decision
The 2.90x GPU speedup is device-measured and repeatable in this run, but it is a MobileNet benchmark result, not proof that the planned I2V graph will achieve the same speedup. Backend selection for ASTRA remains open until an operator-coverage experiment on relevant convolution/attention operations is complete.

## Redmi Note 7 ARM64 NEON INT8 kernel validation — 2026-12-02

Target device: Redmi Note 7, Android / Termux, AArch64.
Source: `astra-redmi-i2v/native/int8/astra_int8_conv_neon.cpp`.
Build: `clang++ -O3 -march=armv8-a+simd`.

### Correctness
- Test shape: Cin=1152, Cout=5760, H=W=8 (spatial=64).
- INT8 input and weights; INT32 accumulation/output.
- Independent scalar INT32 reference comparison.
- Mismatches: 0.
- Maximum integer difference: 0.
- Bit-exact match: TRUE.

### On-device benchmark
Same Redmi device, same kernel and deterministic data; three measured runs per implementation, median reported. Scalar and NEON each received one warm-up call.

| Shape | Scalar median | NEON median | Speedup | Mismatches |
|---|---:|---:|---:|---:|
| Cin=1152, Cout=5760, spatial=16 (4x4) | 146.484 ms | 29.282 ms | 5.00x | 0 |
| Cin=1152, Cout=5760, spatial=64 (8x8) | 891.006 ms | 127.144 ms | 7.01x | 0 |

Interpretation: the standalone ARM64 NEON INT8xINT8-to-INT32 1x1 convolution kernel is bit-exact against the scalar reference and measured 5.00x / 7.01x faster for the tested spatial sizes on this device. These are isolated microbenchmarks, not end-to-end MobileI2V performance. Further work is required for representative layer shapes, memory/layout effects, quantization scaling and full model integration.

## Redmi Note 7 NEON spatial-size sweep — 2026-12-02

Device: Redmi Note 7, Termux, AArch64. Same INT8xINT8 -> INT32 1x1 kernel and scalar reference. Cin=1152, Cout=5760, deterministic data, one warm-up per implementation, three timed runs, median reported for each implementation.

| Spatial shape | Scalar median | NEON median | Speedup | Mismatches |
|---|---:|---:|---:|---:|
| 2x2 (S=4) | 48.963 ms | 36.913 ms | 1.33x | 0 |
| 4x4 (S=16) | 194.817 ms | 29.111 ms | 6.69x | 0 |
| 8x8 (S=64) | 994.564 ms | 128.278 ms | 7.75x | 0 |
| 16x16 (S=256) | 6268.377 ms | 744.044 ms | 8.42x | 0 |

Interpretation: the current kernel vectorizes spatial blocks of 8. At S=4, the entire spatial loop uses the scalar remainder path, so measured gain is small. At S>=8, the NEON vector loop is active; speedup increased with spatial size in this sweep. All tested outputs were bit-exact against the scalar reference. Timings are microbenchmarks and may vary with device frequency/thermal state; they do not represent end-to-end model speed.


## NEON v2 loop-unroll experiment — 2026-12-02

Device: Redmi Note 7, Termux, AArch64. Compared the existing NEON v1 kernel with a v2 variant that unrolls the input-channel loop by four while preserving the output-channel and spatial tiling.

Test shape: Cin=1152, Cout=5760, spatial=64 (8x8). Deterministic INT8 inputs and weights. Scalar reference computed once; v1 and v2 each warmed up and measured three times, median reported.

- V1 vs scalar mismatches: 0.
- V2 vs scalar mismatches: 0.
- V1 vs V2 mismatches: 0.
- V1 median: 126.589 ms.
- V2 median: 122.646 ms.
- V2 speedup over V1: 1.03x.

Decision: the four-channel loop unroll is bit-exact but provides only a marginal 3% gain in this test. Do not replace or complicate the v1 baseline on this evidence alone. Keep v1 as the reference kernel. The next priority is validating the quantized kernel against a real MobileI2V layer's activation/weight tensors and integrating the operator into a representative model execution path. Standalone microbenchmark gains are not end-to-end model gains.


## Android APK NEON JNI validation — 2026-12-02

Target device: Redmi Note 7, Android 10, ABI arm64-v8a.
Artifact: `astra-redmi-i2v-debug.zip` from GitHub Actions; installed APK includes `libastra_probe.so`.
Test executed from the Android app's isolated `NeonProbeActivity`, calling the same `astra_conv1x1_int8` native kernel through JNI.

Observed device report:
- `NEON_COMPILED: YES`
- Shape: Cin=1152, Cout=5760, H=W=8 (spatial=64)
- Kernel time: 128.689 ms (single app-side measurement)
- Mismatches: 0
- Max absolute difference: 0
- `BIT_EXACT: YES`

Interpretation:
- Confirmed: the Android APK loads and executes the ARM64 NEON implementation on the Redmi device through JNI.
- Confirmed: this tested output is bit-exact against the scalar reference.
- The 128.689 ms single run is not a statistically controlled benchmark and should not replace the Termux median benchmark results.
- This is still a standalone operator self-test. It is not yet called by a MobileDiT model layer and does not demonstrate neural I2V inference.

### Next implementation gate

Before connecting this operator to MobileDiT, extract a real target layer's activation and weight tensors from a reproducible model run. Confirm exact tensor layout, quantization scales/zero-points, bias, activation function, and output tolerances. Then implement and test one representative layer end-to-end against the FP16/PyTorch reference. Do not route model execution through the JNI kernel until that layer-level comparison passes.


## Real MobileDiT layer export prepared — 2026-12-02

Added `tools/export_glumbconv_neon.py` to capture the first real model block's
`blocks.0.mlp.inverted_conv.conv` during an ordinary inference forward pass.

Source architecture checked against upstream `hustvl/MobileI2V`:
- `MobileDiT` stores transformer blocks in `self.blocks`.
- The first block constructs `GLUMBConv`.
- `GLUMBConv.inverted_conv` is a dense 1x1 ConvLayer from 1152 to 5760 channels
  for the 300M config (hidden_features=int(1152*2.5)=2880, doubled by GLU).
- The captured convolution input is NCHW; the exporter selects one real frame
  and stores CHW activation, OCxCI weights, bias, and PyTorch FP16 output.
- It additionally exports symmetric int8 activation (per-tensor scale) and
  symmetric int8 weights (per-output-channel scales), zero point 0.

This is an export helper only. It has not yet been executed against a loaded
checkpoint and no real activation/weight artifact has been generated. The next
gate is to attach it to the already-loaded MobileDiT model, run one normal
inference pass, and retain the NPZ artifact. Then implement a converter to the
native raw format and compare the NEON int32 accumulator plus dequantization
and bias against the captured PyTorch FP16 output. Do not claim model-layer
integration before that comparison passes.

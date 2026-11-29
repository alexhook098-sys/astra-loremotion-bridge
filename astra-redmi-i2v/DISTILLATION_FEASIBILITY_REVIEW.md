# Distillation feasibility and upstream risk review (2026-11-29)

## Correction: target is two-step distillation, not "one-step by default"

The MobileI2V paper abstract states that its time-step distillation compresses sampling from more than 20 steps to **two steps**, with a reported 10x speedup. The upstream README reports the 0.27B model and the mobile result, and links the distillation branch for training. The training helper also contains a one-step FlowEuler validation call, but that isolated call is not evidence that the released method's intended production checkpoint is a one-step model.

For ASTRA, the correct initial target is therefore:
- reproduce the paper's **two-step** distilled I2V behavior first;
- treat one-step as a separate experimental ablation, not the expected default;
- do not infer a checkpoint is distilled merely because inference is invoked with `steps=1` or `steps=2`.

Sources:
- Paper: https://arxiv.org/abs/2511.21475
- Upstream README: https://github.com/hustvl/MobileI2V
- Distillation branch: https://github.com/hustvl/MobileI2V/tree/distillation

## Distilled checkpoint availability

The inspected upstream README documents base inference using `hybrid_371.pth` and says users should refer to the distillation branch for distillation training. The branch README and training script provide a training recipe, but no ready-to-download two-step distilled inference checkpoint was identified in the inspected material.

Therefore the current reproducible option is the base checkpoint plus source code. A distilled checkpoint must be located or produced via training before claiming the reduced-step behavior.

## Distillation code has unresolved upstream questions

Upstream issue #15 (opened 2026-06-23, still open when checked) asks for clarification about:
1. discriminator optimizer updates on generator-loss iterations; and
2. DMD scheduler advancement on iterations where the DMD optimizer is skipped.

The report includes a single-GPU, batch-size-1, two-iteration diagnostic. The author explicitly labels these as clarification questions, not confirmed bugs. This does not invalidate the method, but it is a reproducibility risk: ASTRA should not silently patch the training loop or assume intended optimizer semantics.

Issue: https://github.com/hustvl/MobileI2V/issues/15

## Engineering consequence for ASTRA

Do not train the distillation recipe on the Redmi. The training configuration uses teacher, DMD, student, discriminator, video VAE, and Qwen2-0.5B dependencies. Training belongs on a sufficiently capable workstation/cloud GPU.

Next gates:
1. inspect the complete paper's distillation equations and the branch's actual sampling schedule;
2. locate a released two-step checkpoint, including its exact hash, tensor shapes, and license;
3. if absent, decide whether desktop distillation is feasible and clarify upstream optimizer semantics first;
4. separately evaluate a mobile inference graph for the base checkpoint at lower resolution/frame count;
5. measure peak RAM and operator support before Android integration.

## Status

- Genuine I2V architecture: confirmed in upstream code.
- Paper's target distillation: two steps.
- One-step call in validation helper: exists, but not proof of production one-step checkpoint.
- Public ready-made two-step checkpoint: not found in inspected upstream materials.
- Snapdragon 660 inference: unverified.


## Additional audit: what is actually published (2026-11-29)

### Hugging Face checkpoint is a training-start checkpoint, not a validated distilled release

The official Hugging Face model repository currently exposes one file, `hybrid_371.pth` (about 1.07 GB), alongside its model card. In upstream issue #1, the author states on 2026-05-25 that the uploaded checkpoint is **suboptimal** and that it is the only version they can open-source; they say it can accelerate model training. This is materially different from a supported, final, two-step inference checkpoint.

Consequences:
- Do not label `hybrid_371.pth` as a distilled two-step model.
- Do not assume the file alone constitutes a complete runtime: the upstream distillation YAML separately expects video-VAE and Qwen2-0.5B directories.
- Record the exact checkpoint hash and license metadata before redistribution or packaging. The GitHub repository identifies Apache-2.0, while the Hugging Face model card currently labels the model MIT; this discrepancy must be resolved from rights-holder terms before bundling weights.

Sources:
- HF files: https://huggingface.co/hustvl/MobileI2V/tree/main
- Upstream release discussion: https://github.com/hustvl/MobileI2V/issues/1
- GitHub repository: https://github.com/hustvl/MobileI2V

### Distillation config and launch recipe inspected

The official distillation config `MobileI2V_300M_img512_3.yaml` specifies:
- 512×512 training frames, 17 video frames, frame interval 1;
- student, teacher, and DMD model paths all initialized from `./model/hybrid_371.pth`;
- video-VAE latent dimension 128 and spatial downsample 32;
- Qwen2-0.5B text encoder, max length 300, caption channels 896;
- train batch size 2, 1000 epochs, gradient accumulation 1, gradient checkpointing enabled;
- constant LR with CAMEWrapper optimizer, LR 1e-4;
- checkpoints saved every 500 epochs and every 2000 steps.

The launch script runs `torchrun` on CUDA device 0 and calls `train_scripts/add_train_video.py`. This is a GPU training recipe, not a mobile deployment recipe and not evidence of a downloadable student checkpoint.

Sources:
- Config: https://github.com/hustvl/MobileI2V/blob/distillation/configs/mobilei2v_config/MobileI2V_300M_img512_3.yaml
- Launcher: https://github.com/hustvl/MobileI2V/blob/distillation/train_scripts/train_i2v_distill.sh

### Additional upstream reproducibility issue

Upstream issue #14 (opened 2026-06-23, still open when checked) identifies a Python context-manager expression in the distillation loop:
`with accelerator.accumulate(model) and accelerator.accumulate(discriminator) and accelerator.accumulate(dmd_model):`
Under Python boolean-expression semantics, only the final returned context manager is entered. The issue author notes the published config has gradient accumulation 1, so the effect may be invisible in the default setup; the concern is for DDP with accumulation greater than 1. This is a specific code-level reproducibility concern, not proof that the published default results are invalid.

Issue: https://github.com/hustvl/MobileI2V/issues/14

## Updated deployment decision

MobileI2V remains the best evidenced open true-I2V research candidate in this audit, but it is **not yet a deployable Redmi package**. The public checkpoint situation is weaker than a casual reading of the HF model page suggests: one explicitly suboptimal training-start checkpoint is available, while the distilled checkpoint needed for the paper's two-step speed target was not identified.

The next sensible experiment is not APK packaging. It is a reproducible desktop/GPU reference run with the available checkpoint and all required encoders/VAEs, followed by exact tensor/output validation. Only after that can we design a reduced graph and measure whether any subset can fit Adreno 512 / 4 GB RAM.

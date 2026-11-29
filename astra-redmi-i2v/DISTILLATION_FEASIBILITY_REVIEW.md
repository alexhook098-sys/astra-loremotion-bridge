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

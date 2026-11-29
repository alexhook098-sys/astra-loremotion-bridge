# MobileI2V distillation branch audit (2026-11-29)

Reviewed upstream branch `distillation`:
- `README.md`
- `configs/mobilei2v_config/MobileI2V_300M_img512_3.yaml`
- `train_scripts/train_i2v_distill.sh`
- `train_scripts/add_train_video.py`
- `scripts/inference_i2v.py`

## What is newly available

The upstream `distillation` branch contains training code, including `add_train_video.py`, a DMD-style training path, and a dedicated I2V configuration. The branch README asks users to train the distilled model themselves using `train_i2v_distill.sh`; it does not point to a ready-made distilled inference checkpoint.

The I2V config still declares:
- 17 frames;
- 512x512 training dimensions;
- 128 latent channels;
- video VAE;
- Qwen2-0.5B text encoder;
- Mobiledit_300M_P1_D16;
- fp16 mixed precision;
- linear attention.

The distillation script invokes the training entrypoint with this config. The model config points teacher and DMD model paths to the existing `hybrid_371.pth`; these are training dependencies, not a small prebuilt Android model.

## One-step evidence

Inside `train_scripts/add_train_video.py`, the validation/inference helper constructs a FlowEuler sampler and calls:
`flow_solver.sample(z, guide_image, flow_score, steps=1)`.

This is evidence that the distillation workflow evaluates a one-step sample. It does not establish that:
- a final one-step checkpoint has been published;
- the one-step result retains acceptable temporal quality;
- the model is smaller in parameter count or memory;
- the model can execute on Android;
- it can run on Snapdragon 660 / Adreno 512.

The separate `scripts/inference_i2v.py` still defaults to the normal sampling schedule (30 FlowEuler steps unless overridden). A one-step inference flag alone is not equivalent to a one-step distilled checkpoint.

## Updated decision

This is the most promising branch to investigate next because it contains a concrete path toward one-step I2V distillation while preserving the original image-conditioned sampler structure.

However, the training config uses a teacher model, a DMD model, a student model, a discriminator, a video VAE, and Qwen2-0.5B. It is a training recipe, not a mobile inference package. We should not try to train it on the Redmi.

Next work:
1. Inspect the loss implementation to identify exactly which network is the student and whether prompt/image conditioning are retained.
2. Determine whether the distillation branch's one-step validation uses the actual reference image and text conditions, and compare it with the upstream inference path.
3. Search for any released distilled checkpoint and its exact tensor/parameter shape.
4. If no checkpoint exists, treat teacher-assisted distillation as a desktop training task and keep the Android target as inference-only.
5. Estimate model + activation + VAE + encoder peak memory before any mobile export.

## Status

A one-step validation path exists in the training code. A downloadable one-step checkpoint was not found in the inspected branch. Android runtime and Snapdragon 660 compatibility remain unverified.

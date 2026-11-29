# Reference-run specification and verified upstream behavior

Date: 2026-11-29
Upstream: https://github.com/hustvl/MobileI2V

## What the official base inference path actually runs

The official main-branch config `MobileI2V_300M_img512.yaml` specifies:
- 720x1280 input/output image geometry in the data/model config;
- 17 video frames;
- 128 VAE latent channels;
- VAE spatial downsample factor 32;
- VAE temporal compression used by inference as `num_frames // 8 + 1`, hence 3 latent time positions for 17 output frames;
- Qwen2-0.5B text encoder, max text length 300 and 896 caption channels;
- fp16 model mixed precision, with fp32 attention enabled;
- video VAE and Turbo-VAED decoding path.

The inference script initializes Gaussian latent noise, loads the reference image, resizes it to 720x1280, VAE-encodes it, then replaces the first latent time slice with the encoded reference (`torch.lerp(..., 1.0)`). It passes both `guide_image=ref_image` and text condition embeddings into `FlowEuler.sample`. The default sampler schedule in that script is 30 FlowEuler steps unless `--step` overrides it. Thus the published base inference is not a two-step runtime by default.

The distillation branch config `MobileI2V_300M_img512_3.yaml` changes training resolution to 512x512, keeps 17 frames and 128 latent channels, and uses batch size 2. It loads the same `hybrid_371.pth` path for student initialization, teacher, and DMD model; it also constructs a discriminator. This is a training recipe with several simultaneously instantiated networks, not a mobile inference configuration.

The distillation branch validation helper contains a `FlowEuler.sample(..., steps=1)` call. That is a validation sampling choice in the training script; it does not by itself prove that a trained one-step student checkpoint was released or that one-step sampling is the paper's final deployment target.

## Practical consequences

- The original inference command is a GPU/PyTorch reference run, not an Android command.
- The first reproducibility target should be the official base model at the official 17-frame configuration. Record exact source commit, checkpoint hash, VAE hash, Qwen hash, image hash, prompt, seed, sampler step count, output MP4 hash, and peak GPU memory.
- Do not change resolution, number of frames, sampler steps, or prompt encoder during the first baseline run; otherwise the baseline is not comparable.
- Once the baseline works, make one controlled change at a time: 512-square resolution, then reduced temporal length if the architecture supports it, then export/quantization.
- For Android, the first test should measure model load peak RAM, text encoder memory, VAE encoder/decoder memory, denoiser activation peak, and operator coverage independently. File size alone is not a RAM estimate.
- Keep the prompt-conditioning path under explicit test: compare same image/seed with two materially different prompts and verify output latent/video changes. The published Core ML hybrid transformer graph must not be assumed to preserve text conditioning merely because the PyTorch wrapper accepts caption embeddings.

## Two-step distilled checkpoint status

The official distillation README tells users to run `train_scripts/train_i2v_distill.sh` and download the video VAE and Qwen2-0.5B dependencies. The inspected branch config and script show training setup, not a named pre-trained two-step inference checkpoint. No such checkpoint is verified by this audit.

The official main README says the base model uses `hybrid_371.pth` and points to the distillation branch for training. The main-branch inference default is 30 steps. Keep these facts separate.

## References

- Main README and inference command: https://github.com/hustvl/MobileI2V
- Main config: https://github.com/hustvl/MobileI2V/blob/main/configs/mobilei2v_config/MobileI2V_300M_img512.yaml
- Main inference script: https://github.com/hustvl/MobileI2V/blob/main/scripts/inference_i2v.py
- Distillation README: https://github.com/hustvl/MobileI2V/tree/distillation
- Distillation config: https://github.com/hustvl/MobileI2V/blob/distillation/configs/mobilei2v_config/MobileI2V_300M_img512_3.yaml
- Distillation launcher: https://github.com/hustvl/MobileI2V/blob/distillation/train_scripts/train_i2v_distill.sh

## Status

- Official base I2V path inspected at source level: yes.
- Base sampler default: 30 FlowEuler steps.
- Distillation branch uses a one-step validation helper: yes; this is not proof of released one-step weights.
- Ready-to-use two-step distilled checkpoint: not verified.
- Desktop reference MP4 generated in this work session: no (no external CUDA workstation was available).
- Redmi / Adreno 512 inference: not tested.


## Forward-path audit update (2026-11-29)

A direct inspection of upstream `diffusion/model/nets/mobiledit.py` confirms that the PyTorch `Mobiledit.forward` path consumes caption embeddings: `y` passes through `CaptionEmbedder` and then into transformer blocks whose cross-attention uses `self.cross_attn(x, y, mask)`. This is structural evidence of prompt conditioning, but an empirical same-image/same-seed/different-prompt comparison is still required.

The same forward method accepts `guide_image` but does not reference it in its body. Reference-image conditioning is instead represented by the already-initialized/clamped first latent frame and `cond_mask`, with the sampler restoring the first latent frame after each Euler update. The unused parameter should not be interpreted as absence of image conditioning.

The assembled Mobiledit stack contains 16 transformer blocks (7 cross-attention, 1 vanilla, 7 cross-attention, 1 vanilla). The CFG batch, mask and latent shapes still require runtime assertions in the reference run.

Detailed source audit: https://github.com/alexhook098-sys/astra-loremotion-bridge/blob/feature/astra-redmi-i2v-engine/astra-redmi-i2v/MOBILEI2V_FORWARD_PATH_AUDIT_2026-11-29.md

# Checkpoint inventory and deployment gate (2026-11-29)

## MobileI2V public artifacts

The official GitHub README documents the base inference invocation with `model/hybrid_371.pth`. It sends users to the `distillation` branch for the training code; it does not document a separate downloadable two-step student checkpoint or a ready Android package.

The official Hugging Face model page exists and exposes a Files tab, but the public material inspected in this review does not establish a named two-step distilled checkpoint, its sampling schedule, tensor shapes, or hash. Therefore the status remains **not verified / not available for integration** rather than claiming that no such file can exist anywhere.

References:
- GitHub source and base inference: https://github.com/hustvl/MobileI2V
- Hugging Face model page: https://huggingface.co/hustvl/MobileI2V
- Distillation source branch: https://github.com/hustvl/MobileI2V/tree/distillation

## Licensing needs reconciliation before bundling weights

The GitHub repository page identifies the source repository as Apache-2.0, while the Hugging Face model card currently displays MIT. These are not interchangeable. Before redistributing any checkpoint inside an ASTRA APK or model pack, inspect the exact license files and terms attached to the source code and each weight repository revision. Until then, do not bundle or mirror weights.

## Competing leads are not Redmi candidates

- Causal Forcing++ has a public model card describing I2V support and a two-step frame-wise autoregressive model, but it is a separate video-generation family. Its published material does not establish Snapdragon 660 / 4 GB compatibility, so it is not a drop-in alternative.
- Helios-Distilled advertises I2V, but the available model family is not evidence of a compact Adreno 512 runtime.
- Wan 2.2 distilled I2V checkpoints are server-class and far beyond the target device's memory/compute envelope.

These projects are worth tracking for methods and future compression, not integrating into the Redmi build without measured memory and runtime evidence.

## Current engineering decision

1. Keep MobileI2V as the primary architecture research baseline because it is explicitly a 270M I2V model with a mobile-focused hybrid denoiser and a published two-step distillation method.
2. Do not wire the base checkpoint into the Android app yet: the official execution path is CUDA/PyTorch, while the public mobile deployment path is Core ML for iOS 18+, not Android.
3. Do not label any checkpoint "two-step distilled" until the exact weights and matching config/schedule are identified and tested.
4. Before Android inference work, make a reproducible desktop reference run from the official base code, record output and exact asset hashes, then compare a candidate exported graph numerically against the PyTorch reference.
5. The Redmi gate remains strict: genuine image-conditioned new-frame generation, bounded peak memory below practical Android headroom, supported operators on Adreno/CPU, and an actual on-device MP4 test. No optical-flow-only substitute.

## Device status

Snapdragon 660 / Adreno 512 / 4 GB RAM / Android 10 remains **unverified**. The current ASTRA branch contains only an Android scaffold and CI APK build; it does not contain an inference engine or usable model.

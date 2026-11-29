# Official MobileI2V Reference Run — Source-Level Blocker Audit
Date: 2026-11-29
Upstream inspected: https://github.com/hustvl/MobileI2V
Files inspected: README.md, scripts/inference_i2v.py, configs/mobilei2v_config/MobileI2V_300M_img512.yaml

## Why the upstream command is not yet a validated reference harness
The README advertises a CUDA command with --config, --save_path, --model_path, --txt_file and --flow_score. Direct source inspection reveals reproducibility hazards that must be resolved before that command can serve as ASTRA's baseline.

## Confirmed source-level findings

### 1. CLI parsing is overwritten by config parsing
The program calls get_args(), then assigns: config = args = pyrallis.parse(config_class=SanaInference, config_path=args.config). This replaces the parsed CLI namespace with the config object. Consequently, README CLI values for --save_path, --model_path, --txt_file and --flow_score are not demonstrably preserved. Model path and input list may instead come from SanaInference defaults/config resolution. This needs a controlled test or isolated wrapper/fix.

### 2. The supplied prompt argument is not used in the visible inference path
visualize() assigns prompt = config.prompt. The image path comes from the input list, but prompt text comes from config.prompt, not the per-item text. The top-level CLI parser declares --prompt, but the parsed namespace is overwritten as above. A two-prompt conditioning test cannot be trusted until prompt plumbing is corrected and verified.

### 3. The input image is unconditionally resized to 720x1280
The visible transform uses transforms.Resize([720,1280]). This discards source aspect ratio and is not a straightforward 512x512 preprocessing path. Do not assume the YAML's ASPECT_RATIO_512 means the input transform is 512 square.

### 4. The reference latent is inserted and supplied to the sampler
The source encodes the transformed image with the configured video VAE, inserts the result into the first temporal latent slot, and passes the same latent as guide_image to FlowEuler. This confirms a real image-conditioned latent sampling path in the upstream Python implementation. It does not, by itself, prove prompt sensitivity or output quality.

### 5. Default sampling is 30 steps
The script maps flow_euler to 30 steps unless args.step is explicitly set. The two-step target from the paper/distillation work must not be assumed to be the default released inference behavior.

### 6. Runtime dependencies and hardware are not Android-ready
The visible script imports PyTorch, torchvision, OpenCV, PIL, CUDA sampling and model-building code. The README's on-device section describes Core ML export and an iOS app, not an Android/ONNX/QNN/Adreno runtime.

## Required baseline protocol
1. Pin upstream commit SHA and record repository revision.
2. Record hashes and license for hybrid_371.pth, video VAE, Qwen2-0.5B, and Turbo-VAED assets.
3. Repair/override CLI argument plumbing in an isolated ASTRA experiment patch; do not silently alter upstream.
4. Run one fixed image, one fixed prompt, fixed seed, fixed 30-step sampler.
5. Save transformed source image and encoded reference latent shape/dtype.
6. Save sampler input/output shapes and confirm first-frame latent is preserved after each integration step.
7. Repeat with a materially different prompt at the same seed and image. Compare generated non-reference frames; if outputs do not change beyond expected nondeterminism, prompt guidance is not established.
8. Repeat with same prompt and different seed to distinguish prompt effects from random variation.
9. Record wall time by text encoder, VAE encoder, denoising, and VAE decoder; record peak allocated/reserved CUDA memory.
10. Inspect all 17 frames and verify first output frame against the reference; measure identity/scene preservation and temporal artifacts.
11. Only then test the distilled two-step checkpoint, if a validated checkpoint becomes available.

## ASTRA decision
Do not label the public README command as a verified reference run. The architecture has a genuine image-latent conditioning mechanism, but CLI argument flow and prompt conditioning need controlled reproduction. The next engineering task is a minimal, auditable adapter/test harness on a CUDA workstation—not an Android port and not a Redmi test.

Status: source audit complete; no GPU execution performed; no inference result claimed.
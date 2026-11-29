# Upstream reference runner entry-point audit — 2026-11-29

## Finding: the public inference script is not a clean image-path + caption CLI

Inspected upstream `scripts/inference_i2v.py` on `hustvl/MobileI2V` main.

In `visualize()`, for `bs == 1`, the code does:
```python
prompt = data_dict[chunk[0]]["prompt"] if dict_prompt else chunk[0]
image_path = prompt
prompt = config.prompt
...
```
Later, `image_path` is opened as the reference image while `prompt` is appended as the text caption. The `get_args()` parser defines `--prompt`, but the main block then does:
```python
config = args = pyrallis.parse(config_class=SanaInference, config_path=args.config)
```
so the argparse namespace is replaced by the parsed dataclass. The visible script therefore does not provide a straightforward independent CLI argument for reference-image path and caption. In addition, the dataset item is used as the image path in the single-item branch.

## Consequence
Do not run two-prompt tests by merely changing `--prompt` and assuming the reference image remains fixed. The runner must explicitly separate:
- reference image path;
- positive caption;
- empty/unconditional caption;
- seed;
- sampler steps;
- output directory.

## Safe harness strategy
Build a small ASTRA runner or a minimal upstream patch that calls the upstream components directly:
1. Load the official config, VAE, tokenizer/text encoder, Mobiledit checkpoint and null-caption embeddings using upstream builders.
2. Load one reference image once, preprocess and VAE-encode it once.
3. For each test case, reset all relevant RNGs and create latent noise from the same explicit `torch.Generator(device=device)` seed.
4. Encode each caption using the official tokenizer/text encoder and use the official null caption embedding.
5. Construct the same model kwargs and sampler as upstream.
6. Run FlowEuler with the exact same image latent and noise seed for both prompts.
7. Capture latent output before VAE decode; decode to MP4 only after shape checks pass.
8. Log and assert latent, guide, text, mask, timestep, flow-score and prediction shapes.
9. Save config, code revision, checkpoint hashes, input image hash, prompt strings, seed, step count, latent tensor hashes, output video hashes and peak memory.

## Important limitation
This is a source-level entry-point audit, not a runtime result. No model inference or video output was generated here. The next implementation should use the upstream APIs directly rather than pretending the existing CLI already supports separate image and caption inputs.

## Source
https://github.com/hustvl/MobileI2V/blob/main/scripts/inference_i2v.py

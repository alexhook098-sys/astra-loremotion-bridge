# MobileI2V forward-path audit addendum — 2026-11-29

## Scope
Static source inspection of upstream `hustvl/MobileI2V` on `main`, specifically:
- `diffusion/model/nets/mobiledit.py`, class `Mobiledit`, `forward` (lines 630–700 in the inspected revision)
- `scripts/inference_i2v.py`
- `diffusion/flow_euler_sampler.py` (sampler audit recorded separately)

This is a source audit only. No model weights were loaded and no inference was executed.

## Findings

### 1. Text conditioning is present in the PyTorch transformer path
The upstream `Mobiledit.forward`:
- accepts `y` as an argument;
- casts it to the model dtype;
- passes it through `self.y_embedder(y, self.training)`;
- optionally applies `attention_y_norm`;
- passes the resulting embeddings into each transformer block;
- the cross-attention blocks call `self.cross_attn(x, y, mask)`.

Therefore, unlike the published Core ML hybrid export path audited separately, the inspected PyTorch Mobiledit path has an explicit text-conditioning route into cross-attention. This establishes structural prompt conditioning, but not the empirical magnitude or reliability of prompt influence. A controlled same-image/same-seed/different-prompt run is still required.

### 2. `guide_image` is accepted but not consumed in Mobiledit.forward
The signature is:
```python
def forward(self, x, timestep, guide_image, y, cond_mask, flow_score, mask=None, data_info=None, **kwargs):
```
In the inspected function body, `guide_image` is not referenced. The actual image conditioning in this path is represented through:
- the sampler's initial latent construction/replacement of the first temporal latent with the encoded reference latent;
- the `cond_mask` passed to the model;
- the sampler's hard restoration of the first latent frame from the encoded guide latent after each Euler update.

Thus the guide tensor parameter itself is redundant in this forward implementation, while the reference information is carried by the already-conditioned latent tensor and mask. Do not mistake the unused parameter for proof that image conditioning is absent.

### 3. CFG batch handling is partly explicit
The forward function sets `B = x.shape[0]`, computes embeddings for `y`, and handles a mask batch mismatch by repeating `mask` when its batch is smaller than `y`. This appears intended to support the sampler's classifier-free-guidance concatenation of conditional and unconditional text batches.

However, the sampler's guide-image tensor is not similarly expanded at the model-forward boundary, and the forward function does not use it anyway. The crucial shape checks still need an executable reference run across:
- latent batch (CFG doubled);
- text embedding batch (conditional + unconditional);
- mask batch and mask lengths;
- timestep and flow-score batch;
- model output batch and CFG split.

Static inspection alone cannot establish all runtime shapes because helper implementations and exact sampler/model invocation details participate.

### 4. The model architecture is not a trivial mobile-sized graph
The inspected `Mobiledit` has 15 transformer blocks in its assembled stack (7 cross-attention + 1 vanilla + 7 cross-attention + 1 vanilla = 16 blocks; note: the source appends seven, one, seven, one, therefore 16 total). It uses spatial patch embedding, temporal flattening, timestep and flow embeddings, caption embedding, and repeated transformer blocks. The architecture and associated VAE/text encoder/decoder remain a substantial deployment problem for a Snapdragon 660 / 4 GB device.

## Required reference experiment
Before porting, run on a CUDA workstation with the exact upstream checkpoint/config:
1. Same reference image, same seed, prompt A vs prompt B; compare non-reference generated latent frames and decoded frames.
2. Same image and prompt, seed A vs seed B; verify stochastic variation.
3. Verify the first latent frame remains exactly equal to the encoded reference latent after every sampler update.
4. Record all CFG tensor shapes at the model boundary.
5. Record peak GPU memory, model load memory, sampling time, VAE decode time, output frame geometry and MP4 validity.
6. Add a negative/control check with identical prompt and seed to confirm deterministic reproducibility where expected.

## Deployment conclusion
This audit improves confidence that the upstream PyTorch implementation has both reference-frame conditioning and a genuine text-conditioning path. It does **not** establish a working Android/Adreno implementation, memory fit on Redmi Note 7, or a ready distilled checkpoint. Continue treating MobileI2V as a research candidate requiring a reproducible workstation reference run before any mobile port.

## Source references
- https://github.com/hustvl/MobileI2V/blob/main/diffusion/model/nets/mobiledit.py
- https://github.com/hustvl/MobileI2V/blob/main/scripts/inference_i2v.py
- https://github.com/hustvl/MobileI2V/blob/main/diffusion/flow_euler_sampler.py

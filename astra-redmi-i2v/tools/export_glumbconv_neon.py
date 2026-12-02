"""
Export one real MobileI2V GLUMBConv inverted 1x1 convolution for the ASTRA
Redmi NEON JNI kernel.

Call attach_export(model, output_dir) after the MobileDiT model is loaded and
before a normal inference forward pass. The hook captures the first block's
actual input activation, weights, bias and PyTorch output.

The NPZ contains:
  input_fp16: [Cin,H,W]
  weight_fp16: [Cout,Cin]
  bias_fp16: [Cout]
  output_fp16: [Cout,H,W]
  input_int8: [Cin,H,W]
  weight_int8: [Cout,Cin]
  input_scale: scalar
  weight_scales: [Cout] (per-output-channel)
  metadata_json: UTF-8 JSON scalar

Quantization is symmetric, zero-point=0. This is an export/calibration artifact,
not yet an Android model runtime.
"""
import json
import os
import numpy as np
import torch


def _symmetric_int8(tensor, dims=None):
    x = tensor.detach().float()
    if dims is None:
        maximum = x.abs().max().clamp_min(1e-12)
        scale = maximum / 127.0
    else:
        maximum = x.abs().amax(dim=dims).clamp_min(1e-12)
        scale = maximum / 127.0
    q = torch.round(x / (scale if dims is None else scale.reshape(-1, *([1] * (x.ndim - 1)))))
    q = q.clamp(-127, 127).to(torch.int8)
    return q, scale


class GLUMBConvNeonExporter:
    def __init__(self, model, output_dir, block_index=0):
        self.model = model
        self.output_dir = output_dir
        self.block_index = block_index
        self.handle = None
        self.exported = False

    def attach(self):
        blocks = getattr(self.model, "blocks", None)
        if blocks is None:
            raise AttributeError("Model has no .blocks collection; inspect model.blocks before exporting.")
        block = blocks[self.block_index]
        conv = block.mlp.inverted_conv.conv
        if conv.kernel_size != (1, 1) or conv.groups != 1:
            raise ValueError(f"Expected dense 1x1 conv, got kernel={conv.kernel_size}, groups={conv.groups}")
        if conv.in_channels != 1152 or conv.out_channels != 5760:
            raise ValueError(
                f"Unexpected target shape: {conv.in_channels}->{conv.out_channels}; "
                "this exporter is pinned to the validated Redmi kernel dimensions."
            )
        self.handle = conv.register_forward_hook(self._hook)
        return self

    def _hook(self, module, inputs, output):
        if self.exported:
            return
        x = inputs[0].detach()
        y = output.detach()
        if x.ndim != 4 or y.ndim != 4:
            raise ValueError(f"Expected NCHW activations, got input={tuple(x.shape)} output={tuple(y.shape)}")

        # Capture one actual frame/token-grid sample; no synthetic input.
        x = x[0].contiguous()
        y = y[0].contiguous()
        w = module.weight.detach().squeeze(-1).squeeze(-1).contiguous()
        b = module.bias.detach().contiguous() if module.bias is not None else torch.zeros(
            module.out_channels, device=module.weight.device, dtype=module.weight.dtype
        )

        qi, si = _symmetric_int8(x)
        qw, sw = _symmetric_int8(w, dims=1)

        os.makedirs(self.output_dir, exist_ok=True)
        path = os.path.join(self.output_dir, "glumbconv_block0_inverted_conv.npz")
        metadata = {
            "source": "real MobileI2V model forward hook",
            "block_index": self.block_index,
            "layer": f"blocks.{self.block_index}.mlp.inverted_conv.conv",
            "layout_input": "CHW",
            "layout_weight": "OC_CI",
            "layout_output": "CHW",
            "input_shape": list(x.shape),
            "weight_shape": list(w.shape),
            "output_shape": list(y.shape),
            "input_quantization": "symmetric per-tensor int8, zero_point=0",
            "weight_quantization": "symmetric per-output-channel int8, zero_point=0",
            "input_scale": float(si.item()),
            "weight_scales": [float(v) for v in sw.cpu().tolist()],
            "bias_dtype": str(b.dtype),
            "activation_dtype": str(x.dtype),
        }
        np.savez_compressed(
            path,
            input_fp16=x.float().cpu().numpy().astype(np.float16),
            weight_fp16=w.float().cpu().numpy().astype(np.float16),
            bias_fp16=b.float().cpu().numpy().astype(np.float16),
            output_fp16=y.float().cpu().numpy().astype(np.float16),
            input_int8=qi.cpu().numpy(),
            weight_int8=qw.cpu().numpy(),
            input_scale=np.asarray(float(si.item()), dtype=np.float32),
            weight_scales=sw.cpu().numpy().astype(np.float32),
            metadata_json=np.asarray(json.dumps(metadata, ensure_ascii=False)),
        )
        self.exported = True
        print("ASTRA_NEON_EXPORT_OK")
        print("FILE:", path)
        print("INPUT_CHW:", tuple(x.shape))
        print("WEIGHT_OC_CI:", tuple(w.shape))
        print("OUTPUT_CHW:", tuple(y.shape))
        print("INPUT_SCALE:", float(si.item()))
        print("WEIGHT_SCALE_RANGE:", float(sw.min().item()), float(sw.max().item()))

    def close(self):
        if self.handle is not None:
            self.handle.remove()
            self.handle = None


def attach_export(model, output_dir="/content/astra_neon_export", block_index=0):
    """Attach exporter; call exporter.close() after one real model forward."""
    return GLUMBConvNeonExporter(model, output_dir, block_index).attach()

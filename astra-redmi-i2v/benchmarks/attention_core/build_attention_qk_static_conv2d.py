#!/usr/bin/env python3
"""Static-filter Conv2D control for Redmi TFLite GPU delegate testing.

The filter is embedded as a constant model weight. This isolates Conv2D
backend support from the dynamic second-input filter layout used by the QK
probe. It is a compatibility control, not a generative model.
"""
import json
import numpy as np
import tensorflow as tf

B, H, S, D = 1, 4, 64, 16
Q_SHAPE = (B, S, 1, H * D)
FILTER_SHAPE = (1, 1, H * D, H * S)
SCORE_SHAPE = (B, H, S, S)

q = tf.keras.Input(batch_shape=Q_SHAPE, dtype=tf.float32, name="query_channels_packed")
conv = tf.keras.layers.Conv2D(
    filters=H * S, kernel_size=1, strides=1, padding="valid",
    use_bias=False, trainable=False, name="qk_static_conv2d"
)
_ = conv(q)
weights = np.zeros(FILTER_SHAPE, dtype=np.float32)
# Deterministic block-diagonal filter. Each head reads only its own D channels.
rng = np.random.default_rng(20261201)
for head in range(H):
    block = rng.standard_normal((D, S), dtype=np.float32) / np.sqrt(D)
    weights[0, 0, head * D:(head + 1) * D, head * S:(head + 1) * S] = block
conv.set_weights([weights])

scores_flat = conv(q)
scores_heads = tf.keras.layers.Reshape((H, S, S), name="scores_heads")(scores_flat)
scaled = tf.keras.layers.Rescaling(scale=D ** -0.5, name="scale_scores")(scores_heads)
output = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(scaled)
model = tf.keras.Model(q, output, name="astra_attention_qk_static_filter")

converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
converter.optimizations = []
blob = converter.convert()

out = "attention_qk_static_conv2d_fp32.tflite"
with open(out, "wb") as f:
    f.write(blob)
interpreter = tf.lite.Interpreter(model_content=blob)
interpreter.allocate_tensors()
ops = sorted({item["op_name"] for item in interpreter._get_ops_details()})
manifest = {
    "tensorflow": tf.__version__,
    "tflite_model": out,
    "model_bytes": len(blob),
    "precision": "FP32",
    "inputs": {"count": 1, "query_shape": list(Q_SHAPE)},
    "embedded_constant_filter_shape": list(FILTER_SHAPE),
    "output": list(SCORE_SHAPE),
    "graph": "CONV_2D with embedded constant filter -> RESHAPE -> scale -> SOFTMAX",
    "operators": ops,
    "purpose": "diagnostic control for static-filter Conv2D delegate compatibility; not a trained I2V model"
}
with open("attention_qk_static_conv2d_manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)
print(json.dumps(manifest, indent=2))

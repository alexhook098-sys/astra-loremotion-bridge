#!/usr/bin/env python3
"""Build a compact Conv2D-based QK attention compatibility probe.

Q is packed as [1,S,1,H*D]. K is prepacked outside the graph as a
block-diagonal Conv2D filter [1,1,H*D,H*S]. A 1x1 Conv2D then computes
independent per-head Q dot K scores. Packing is excluded from benchmark.
This is a TFLite operator compatibility probe, not a trained I2V model.
"""
import json
import tensorflow as tf

B, H, S, D = 1, 4, 64, 16
Q_SHAPE = (B, S, 1, H * D)
FILTER_SHAPE = (1, 1, H * D, H * S)
SCORE_SHAPE = (B, H, S, S)

q = tf.keras.Input(batch_shape=Q_SHAPE, dtype=tf.float32, name="query_channels_packed")
k_filter = tf.keras.Input(batch_shape=FILTER_SHAPE, dtype=tf.float32, name="key_block_diagonal_filter")

scores_flat = tf.keras.layers.Lambda(
    lambda xs: tf.nn.conv2d(xs[0], xs[1], strides=[1, 1, 1, 1], padding="VALID"),
    name="qk_conv2d",
)([q, k_filter])
scores_heads = tf.keras.layers.Reshape((H, S, S), name="scores_heads")(scores_flat)
scaled = tf.keras.layers.Rescaling(scale=D ** -0.5, name="scale_scores")(scores_heads)
weights = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(scaled)
model = tf.keras.Model([q, k_filter], weights, name="astra_attention_qk_conv2d")

converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
converter.optimizations = []
blob = converter.convert()

out = "attention_qk_conv2d_fp32.tflite"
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
    "inputs": {
        "count": 2,
        "query_shape": list(Q_SHAPE),
        "key_filter_shape": list(FILTER_SHAPE),
        "total_fp32_input_bytes": (B * S * H * D + H * S * D * H * S // H) * 4,
    },
    "output": list(SCORE_SHAPE),
    "graph": "dynamic 1x1 CONV_2D -> RESHAPE -> scale -> SOFTMAX",
    "operators": ops,
    "preprocessing": "Q channel packing and K block-diagonal filter packing are external and excluded from measured graph",
    "purpose": "test whether Conv2D provides a compact fully GPU-delegated QK path; compatibility probe only, not a trained generative model"
}
with open("attention_qk_conv2d_manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)
print(json.dumps(manifest, indent=2))

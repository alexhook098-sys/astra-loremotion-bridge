#!/usr/bin/env python3
"""Create a fixed-shape FP32 scaled-dot-product attention core for TFLite 2.14."""
import json
import tensorflow as tf

SEQ = 64
HEADS = 4
HEAD_DIM = 16
SHAPE = (1, HEADS, SEQ, HEAD_DIM)

q = tf.keras.Input(shape=SHAPE[1:], batch_size=1, name="query")
k = tf.keras.Input(shape=SHAPE[1:], batch_size=1, name="key")
v = tf.keras.Input(shape=SHAPE[1:], batch_size=1, name="value")

# QK^T -> scale -> softmax -> attention weights * V
scores = tf.keras.layers.Lambda(
    lambda xs: tf.matmul(xs[0], xs[1], transpose_b=True),
    name="query_key_matmul",
)([q, k])
scale = tf.keras.layers.Lambda(
    lambda x: x * tf.constant(HEAD_DIM ** -0.5, dtype=tf.float32),
    name="scale_scores",
)(scores)
weights = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(scale)
context = tf.keras.layers.Lambda(
    lambda xs: tf.matmul(xs[0], xs[1]),
    name="attention_value_matmul",
)([weights, v])

model = tf.keras.Model(inputs=[q, k, v], outputs=context, name="astra_attention_core")
converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
converter.optimizations = []
blob = converter.convert()

out = "attention_core_fp32.tflite"
with open(out, "wb") as f:
    f.write(blob)

manifest = {
    "tensorflow": tf.__version__,
    "tflite_model": out,
    "model_bytes": len(blob),
    "precision": "FP32",
    "inputs": {
        "query": list(SHAPE),
        "key": list(SHAPE),
        "value": list(SHAPE)
    },
    "output": list(SHAPE),
    "attention": "softmax((Q @ K^T) / sqrt(16)) @ V",
    "expected_core_ops": ["BATCH_MATMUL", "MUL", "SOFTMAX", "BATCH_MATMUL"],
    "purpose": "operator coverage and CPU-vs-GPU benchmark; not a trained generative model"
}
with open("attention_core_manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)
print(json.dumps(manifest, indent=2))

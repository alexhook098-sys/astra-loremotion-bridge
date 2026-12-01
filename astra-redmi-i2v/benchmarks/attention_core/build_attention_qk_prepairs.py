#!/usr/bin/env python3
"""Build a QK attention probe with pre-expanded pair tensors.

This deliberately moves pair expansion outside the tested graph. It tests
whether TFLite 2.14 GPU OpenGL can execute same-shape MUL + SUM on a flattened
rank-4 tensor, followed by reshape and Softmax. It is a backend probe only.
"""
import json
import tensorflow as tf

B, H, S, D = 1, 4, 64, 16
PAIR_SHAPE = (B, H, S * S, D)
SCORE_SHAPE = (B, H, S, S)

q_pairs = tf.keras.Input(shape=PAIR_SHAPE[1:], batch_size=B, name="query_pairs")
k_pairs = tf.keras.Input(shape=PAIR_SHAPE[1:], batch_size=B, name="key_pairs")

products = tf.keras.layers.Multiply(name="pairwise_mul")([q_pairs, k_pairs])
dot_flat = tf.keras.layers.Lambda(
    lambda x: tf.reduce_sum(x, axis=-1),
    name="pairwise_reduce_sum",
)(products)
scores = tf.keras.layers.Reshape(SCORE_SHAPE[1:], name="scores_reshape")(dot_flat)
scaled = tf.keras.layers.Lambda(
    lambda x: x * tf.constant(D ** -0.5, dtype=tf.float32),
    name="scale_scores",
)(scores)
weights = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(scaled)

model = tf.keras.Model([q_pairs, k_pairs], weights, name="astra_attention_qk_preexpanded")
converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
converter.optimizations = []
blob = converter.convert()

out = "attention_qk_preexpanded_fp32.tflite"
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
    "inputs": {"query_pairs": list(PAIR_SHAPE), "key_pairs": list(PAIR_SHAPE)},
    "output": list(SCORE_SHAPE),
    "graph": "same-shape MUL -> REDUCE_SUM(axis=-1) -> RESHAPE -> scale -> SOFTMAX",
    "operators": ops,
    "pair_expansion": "performed before model invocation; excluded from measured graph",
    "memory_tradeoff": "two inputs each contain 1*4*64*64*16 FP32 values (~4 MiB each); this is a backend compatibility probe, not an efficient end-to-end attention implementation",
    "purpose": "isolate GPU OpenGL support for same-shape MUL and rank-4 REDUCE_SUM; not a trained generative model"
}
with open("attention_qk_preexpanded_manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)
print(json.dumps(manifest, indent=2))

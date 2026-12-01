#!/usr/bin/env python3
"""Build an FP32 QK probe using elementwise MUL + ADD instead of REDUCE_SUM.

Each feature plane is supplied as a separate [B,H,S*S] tensor. Packing/slicing
Q and K into these planes is outside the measured graph. This is deliberately
a backend-compatibility experiment, not an efficient end-to-end attention
implementation or a trained generative model.
"""
import json
import tensorflow as tf

B, H, S, D = 1, 4, 64, 16
PLANE_SHAPE = (B, H, S * S)
SCORE_SHAPE = (B, H, S, S)

inputs = []
terms = []
for d in range(D):
    q = tf.keras.Input(batch_shape=PLANE_SHAPE, dtype=tf.float32, name=f"q_feature_{d:02d}")
    k = tf.keras.Input(batch_shape=PLANE_SHAPE, dtype=tf.float32, name=f"k_feature_{d:02d}")
    inputs.extend([q, k])
    terms.append(tf.keras.layers.Multiply(name=f"mul_feature_{d:02d}")([q, k]))

acc = terms[0]
for d in range(1, D):
    acc = tf.keras.layers.Add(name=f"add_feature_{d:02d}")([acc, terms[d]])

scores = tf.keras.layers.Reshape(SCORE_SHAPE[1:], name="scores_reshape")(acc)
scaled = tf.keras.layers.Rescaling(scale=D ** -0.5, name="scale_scores")(scores)
weights = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(scaled)
model = tf.keras.Model(inputs, weights, name="astra_attention_qk_mul_add")

converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
converter.optimizations = []
blob = converter.convert()

out = "attention_qk_mul_add_fp32.tflite"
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
    "inputs": {"count": 2 * D, "each_shape": list(PLANE_SHAPE),
               "meaning": "separate Q_d*K_d feature planes; 16 Q/K pairs"},
    "output": list(SCORE_SHAPE),
    "graph": "16 same-shape MUL operations -> 15 ADD operations -> RESHAPE -> scale -> SOFTMAX",
    "operators": ops,
    "preprocessing": "Q/K feature-plane packing is external and excluded from measured graph",
    "memory_tradeoff": "32 FP32 input planes, approximately 8 MiB total; compatibility probe only",
    "purpose": "test GPU OpenGL implementations for elementwise MUL and ADD without REDUCE_SUM; not a trained generative model"
}
with open("attention_qk_mul_add_manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)
print(json.dumps(manifest, indent=2))

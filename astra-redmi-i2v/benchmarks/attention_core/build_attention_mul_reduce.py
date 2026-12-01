#!/usr/bin/env python3
"""Build a fixed-shape attention probe using broadcast MUL + REDUCE_SUM.

This is mathematically equivalent to QK^T and weights*V for the fixed
[1,4,64,16] test shape, but deliberately trades memory for operator coverage.
It is a backend experiment, not a trained or production I2V model.
"""
import json
import tensorflow as tf

SEQ = 64
HEADS = 4
HEAD_DIM = 16
SHAPE = (1, HEADS, SEQ, HEAD_DIM)

q = tf.keras.Input(shape=SHAPE[1:], batch_size=1, name="query")
k = tf.keras.Input(shape=SHAPE[1:], batch_size=1, name="key")
v = tf.keras.Input(shape=SHAPE[1:], batch_size=1, name="value")

def qk_reduce(xs):
    query, key = xs
    # [B,H,S,1,D] * [B,H,1,S,D] -> [B,H,S,S,D] -> [B,H,S,S]
    products = tf.expand_dims(query, axis=-2) * tf.expand_dims(key, axis=-3)
    return tf.reduce_sum(products, axis=-1)

def av_reduce(xs):
    weights, value = xs
    # [B,H,S,S,1] * [B,H,1,S,D] -> [B,H,S,S,D] -> [B,H,S,D]
    products = tf.expand_dims(weights, axis=-1) * tf.expand_dims(value, axis=-3)
    return tf.reduce_sum(products, axis=-2)

scores = tf.keras.layers.Lambda(qk_reduce, name="query_key_mul_reduce")([q, k])
scale = tf.keras.layers.Lambda(
    lambda x: x * tf.constant(HEAD_DIM ** -0.5, dtype=tf.float32),
    name="scale_scores",
)(scores)
weights = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(scale)
context = tf.keras.layers.Lambda(av_reduce, name="attention_value_mul_reduce")([weights, v])

model = tf.keras.Model(inputs=[q, k, v], outputs=context, name="astra_attention_mul_reduce")
converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
converter.optimizations = []
blob = converter.convert()

out = "attention_mul_reduce_fp32.tflite"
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
    "inputs": {"query": list(SHAPE), "key": list(SHAPE), "value": list(SHAPE)},
    "output": list(SHAPE),
    "matmul_replacement": "broadcast MUL + REDUCE_SUM",
    "attention": "softmax((sum(Q[...,None,:] * K[:, :, None, ...], axis=-1)) / sqrt(16)) @ V via broadcast MUL + REDUCE_SUM",
    "operators": ops,
    "purpose": "test whether TFLite 2.14 GPU OpenGL supports a mathematically equivalent attention decomposition; not a trained generative model",
    "tradeoff": "materializes [1,4,64,64,16] intermediates; memory/performance may be worse than fused matmul"
}
with open("attention_mul_reduce_manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)
print(json.dumps(manifest, indent=2))

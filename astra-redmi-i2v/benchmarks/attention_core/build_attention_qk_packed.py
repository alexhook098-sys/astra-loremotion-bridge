#!/usr/bin/env python3
"""Build a packed-input QK attention compatibility probe.

Q and K each arrive as one FP32 tensor [B,H,S*S,D]. The graph extracts
individual feature channels with STRIDED_SLICE, multiplies matching Q/K
planes, accumulates with ADD, then reshapes/scales/applies Softmax.
This tests whether reducing external input bindings avoids the OpenGL
shader binding limit. Packing Q/K before invocation is excluded from timing.
"""
import json
import tensorflow as tf

B, H, S, D = 1, 4, 64, 16
PACKED_SHAPE = (B, H, S * S, D)
PLANE_SHAPE = (B, H, S * S)
SCORE_SHAPE = (B, H, S, S)

q = tf.keras.Input(batch_shape=PACKED_SHAPE, dtype=tf.float32, name="query_packed")
k = tf.keras.Input(batch_shape=PACKED_SHAPE, dtype=tf.float32, name="key_packed")

terms = []
for d in range(D):
    begin = [0, 0, 0, d]
    size = [B, H, S * S, 1]
    qd = tf.keras.layers.Lambda(
        lambda x, b=begin, z=size: tf.slice(x, b, z),
        name=f"query_slice_{d:02d}",
    )(q)
    kd = tf.keras.layers.Lambda(
        lambda x, b=begin, z=size: tf.slice(x, b, z),
        name=f"key_slice_{d:02d}",
    )(k)
    qd = tf.keras.layers.Reshape(PLANE_SHAPE[1:], name=f"query_plane_{d:02d}")(qd)
    kd = tf.keras.layers.Reshape(PLANE_SHAPE[1:], name=f"key_plane_{d:02d}")(kd)
    terms.append(tf.keras.layers.Multiply(name=f"mul_feature_{d:02d}")([qd, kd]))

acc = terms[0]
for d in range(1, D):
    acc = tf.keras.layers.Add(name=f"add_feature_{d:02d}")([acc, terms[d]])

scores = tf.keras.layers.Reshape(SCORE_SHAPE[1:], name="scores_reshape")(acc)
scaled = tf.keras.layers.Rescaling(scale=D ** -0.5, name="scale_scores")(scores)
weights = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(scaled)
model = tf.keras.Model([q, k], weights, name="astra_attention_qk_packed")

converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
converter.optimizations = []
blob = converter.convert()

out = "attention_qk_packed_fp32.tflite"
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
    "inputs": {"count": 2, "query_shape": list(PACKED_SHAPE),
               "key_shape": list(PACKED_SHAPE), "total_fp32_input_bytes": 2 * B * H * S * S * D * 4},
    "output": list(SCORE_SHAPE),
    "graph": "32 constant feature slices -> 16 MUL -> 15 ADD -> RESHAPE -> scale -> SOFTMAX",
    "operators": ops,
    "preprocessing": "Q/K packing into two tensors is external and excluded from measured graph",
    "purpose": "test whether two packed inputs avoid the OpenGL shader binding limit; compatibility probe only, not a trained generative model"
}
with open("attention_qk_packed_manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)
print(json.dumps(manifest, indent=2))

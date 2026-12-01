#!/usr/bin/env python3
"""Create a standalone FP32 Softmax probe matching the Attention score tensor."""
import json
import tensorflow as tf

SHAPE = (1, 4, 64, 64)
x = tf.keras.Input(shape=SHAPE[1:], batch_size=1, dtype=tf.float32, name="scores")
y = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(x)
model = tf.keras.Model(inputs=x, outputs=y, name="astra_softmax_probe")
converter = tf.lite.TFLiteConverter.from_keras_model(model)
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
converter.optimizations = []
blob = converter.convert()
out = "attention_softmax_fp32.tflite"
with open(out, "wb") as f:
    f.write(blob)
manifest = {
    "tensorflow": tf.__version__,
    "tflite_model": out,
    "model_bytes": len(blob),
    "precision": "FP32",
    "input": list(SHAPE),
    "output": list(SHAPE),
    "operation": "Softmax(axis=-1)",
    "purpose": "standalone Softmax CPU/GPU delegate compatibility and latency probe"
}
with open("attention_softmax_manifest.json", "w") as f:
    json.dump(manifest, f, indent=2)
print(json.dumps(manifest, indent=2))

#!/usr/bin/env python3
"""Build FP32 standalone Softmax probes at several attention score sizes."""
import json
import tensorflow as tf

for side in (128, 256, 512):
    shape = (1, 4, side, side)
    x = tf.keras.Input(shape=shape[1:], batch_size=1, dtype=tf.float32, name="scores")
    y = tf.keras.layers.Softmax(axis=-1, name="attention_softmax")(x)
    model = tf.keras.Model(inputs=x, outputs=y, name=f"astra_softmax_probe_{side}")
    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS]
    converter.optimizations = []
    blob = converter.convert()
    out = f"attention_softmax_{side}_fp32.tflite"
    with open(out, "wb") as f:
        f.write(blob)
    manifest = {
        "tensorflow": tf.__version__,
        "tflite_model": out,
        "model_bytes": len(blob),
        "precision": "FP32",
        "input": list(shape),
        "output": list(shape),
        "operation": "Softmax(axis=-1)",
        "purpose": "standalone Softmax scaling benchmark; fixed attention-head dimensions"
    }
    with open(f"attention_softmax_{side}_manifest.json", "w") as f:
        json.dump(manifest, f, indent=2)
    print(json.dumps(manifest, indent=2))

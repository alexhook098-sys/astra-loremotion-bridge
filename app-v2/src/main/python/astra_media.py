"""Small on-device image helpers for ASTRA Media Studio.
Uses Pillow (HPND license); no network access and no telemetry.
"""
from PIL import Image, ImageOps

def image_info(path):
    with Image.open(path) as source:
        image = ImageOps.exif_transpose(source)
        return {
            "width": int(image.width),
            "height": int(image.height),
            "format": str(image.format or ""),
            "mode": str(image.mode),
            "aspect_ratio": round(image.width / max(1, image.height), 5),
        }

def make_thumbnail(source_path, target_path, max_size=512):
    with Image.open(source_path) as source:
        image = ImageOps.exif_transpose(source)
        image.thumbnail((int(max_size), int(max_size)), Image.Resampling.LANCZOS)
        if image.mode not in ("RGB", "RGBA"):
            image = image.convert("RGBA" if "transparency" in image.info else "RGB")
        image.save(target_path, format="PNG", optimize=True)
    return target_path

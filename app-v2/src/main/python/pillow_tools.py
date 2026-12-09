from PIL import Image, ImageOps, ImageEnhance, ImageFilter, ImageDraw
import json
import os

FILTERS = {
    "Original": "Оригинал",
    "Cinema": "Кино",
    "Neon": "Неон",
    "Warm Film": "Тёплая плёнка",
    "Cold Noir": "Холодный нуар",
    "Vintage": "Винтаж",
    "Horror": "Хоррор",
    "Mono": "Чёрно-белый",
}

def _apply_filter(image, name):
    image = image.convert("RGB")
    if name == "Cinema":
        image = ImageEnhance.Color(image).enhance(0.82)
        image = ImageEnhance.Contrast(image).enhance(1.18)
        overlay = Image.new("RGB", image.size, (14, 24, 48))
        image = Image.blend(image, overlay, 0.10)
    elif name == "Neon":
        image = ImageEnhance.Color(image).enhance(1.55)
        image = ImageEnhance.Contrast(image).enhance(1.14)
        overlay = Image.new("RGB", image.size, (38, 8, 70))
        image = Image.blend(image, overlay, 0.08)
    elif name == "Warm Film":
        image = ImageEnhance.Color(image).enhance(0.92)
        overlay = Image.new("RGB", image.size, (255, 174, 92))
        image = Image.blend(image, overlay, 0.12)
        image = ImageEnhance.Contrast(image).enhance(0.96)
    elif name == "Cold Noir":
        image = ImageOps.grayscale(image).convert("RGB")
        image = ImageEnhance.Contrast(image).enhance(1.28)
        overlay = Image.new("RGB", image.size, (55, 85, 125))
        image = Image.blend(image, overlay, 0.16)
    elif name == "Vintage":
        image = ImageEnhance.Color(image).enhance(0.68)
        image = ImageEnhance.Contrast(image).enhance(0.92)
        overlay = Image.new("RGB", image.size, (190, 145, 92))
        image = Image.blend(image, overlay, 0.13)
    elif name == "Horror":
        image = ImageEnhance.Color(image).enhance(0.58)
        image = ImageEnhance.Contrast(image).enhance(1.35)
        overlay = Image.new("RGB", image.size, (45, 72, 48))
        image = Image.blend(image, overlay, 0.20)
    elif name == "Mono":
        image = ImageOps.grayscale(image).convert("RGB")
    return image

def _auto_enhance(image):
    """Gentle adaptive enhancement; preserves natural color and avoids aggressive clipping."""
    image = ImageOps.autocontrast(image, cutoff=0.6)
    mean = sum(image.convert("L").resize((1, 1)).getpixel((0, 0)) for _ in range(1))
    if mean < 92:
        image = ImageEnhance.Brightness(image).enhance(1.08)
    elif mean > 178:
        image = ImageEnhance.Brightness(image).enhance(0.96)
    image = ImageEnhance.Color(image).enhance(1.06)
    image = ImageEnhance.Sharpness(image).enhance(1.10)
    return image


def process_image(input_path, output_path, max_width=1280, brightness=100,
                  contrast=100, saturation=100, sharpness=100,
                  filter_name="Original", rotate=0, crop_mode="none", auto_enhance=False):
    try:
        max_width = int(max_width)
        if max_width < 64 or max_width > 8192:
            raise ValueError("Ширина должна быть от 64 до 8192 пикселей.")
        with Image.open(input_path) as source:
            image = ImageOps.exif_transpose(source)
            original_width, original_height = image.size
            original_bytes = os.path.getsize(input_path)
            if image.mode in ("RGBA", "LA") or "transparency" in image.info:
                rgba = image.convert("RGBA")
                bg = Image.new("RGBA", rgba.size, (255, 255, 255, 255))
                bg.alpha_composite(rgba)
                image = bg.convert("RGB")
            else:
                image = image.convert("RGB")

            if crop_mode in ("square", "portrait", "landscape"):
                w, h = image.size
                ratio = {"square": 1.0, "portrait": 4.0/5.0, "landscape": 16.0/9.0}[crop_mode]
                current = w / h
                if current > ratio:
                    nw = int(h * ratio)
                    left = (w - nw) // 2
                    image = image.crop((left, 0, left + nw, h))
                else:
                    nh = int(w / ratio)
                    top = (h - nh) // 2
                    image = image.crop((0, top, w, top + nh))

            if rotate:
                image = image.rotate(-int(rotate) % 360, expand=True)

            if auto_enhance:
                image = _auto_enhance(image)

            image = _apply_filter(image, filter_name)
            image = ImageEnhance.Brightness(image).enhance(max(0, int(brightness)) / 100.0)
            image = ImageEnhance.Contrast(image).enhance(max(0, int(contrast)) / 100.0)
            image = ImageEnhance.Color(image).enhance(max(0, int(saturation)) / 100.0)
            image = ImageEnhance.Sharpness(image).enhance(max(0, int(sharpness)) / 100.0)

            if image.width > max_width:
                new_height = max(1, round(image.height * max_width / image.width))
                image = image.resize((max_width, new_height), Image.Resampling.LANCZOS)

            image.save(output_path, format="JPEG", quality=92, optimize=True)
            output_bytes = os.path.getsize(output_path)
            return json.dumps({
                "ok": True, "width": image.width, "height": image.height,
                "original_width": original_width, "original_height": original_height,
                "original_bytes": original_bytes, "output_bytes": output_bytes,
                "saved_bytes": max(0, original_bytes - output_bytes),
                "saved_percent": round(max(0, original_bytes-output_bytes) * 100.0 / max(1, original_bytes), 1)
            }, ensure_ascii=False)
    except Exception as exc:
        return json.dumps({"ok": False, "error": str(exc)}, ensure_ascii=False)

def resize_image(input_path, output_path, max_width):
    return process_image(input_path, output_path, max_width)

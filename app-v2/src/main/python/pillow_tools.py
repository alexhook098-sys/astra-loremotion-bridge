from PIL import Image, ImageOps
import json

def resize_image(input_path, output_path, max_width):
    try:
        max_width = int(max_width)
        if max_width < 64 or max_width > 8192:
            raise ValueError("Ширина должна быть от 64 до 8192 пикселей.")
        with Image.open(input_path) as source:
            image = ImageOps.exif_transpose(source)
            original_width, original_height = image.size
            if original_width < 1 or original_height < 1:
                raise ValueError("Некорректный размер изображения.")
            if original_width > max_width:
                new_height = max(1, round(original_height * max_width / original_width))
                image = image.resize((max_width, new_height), Image.Resampling.LANCZOS)
            if image.mode in ("RGBA", "LA") or "transparency" in image.info:
                rgba = image.convert("RGBA")
                background = Image.new("RGB", rgba.size, (255, 255, 255))
                background.paste(rgba, mask=rgba.getchannel("A"))
                image = background
            else:
                image = image.convert("RGB")
            image.save(output_path, format="JPEG", quality=92, optimize=True)
            return json.dumps({"ok": True, "width": image.width, "height": image.height,
                               "original_width": original_width, "original_height": original_height})
    except Exception as exc:
        return json.dumps({"ok": False, "error": str(exc)})

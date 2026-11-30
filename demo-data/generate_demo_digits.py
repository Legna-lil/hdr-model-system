"""Generate synthetic handwritten-digit ZIPs used for demos and manual testing.

Images follow the dataset standard exactly: 28×28, 8-bit grayscale PNG, bright digit on a
dark background, centred, one digit per file. Nothing is resized on import.

Usage (from the repository root):
    python docs/demo-data/generate_demo_digits.py
"""

import io
from pathlib import Path
import random
import zipfile

from PIL import Image, ImageDraw, ImageFont

OUT = Path(__file__).resolve().parent
FONT = "C:/Windows/Fonts/segoepr.ttf"  # Segoe Print, present on Windows 10/11
CANVAS = 28


def render(digit, seed):
    rng = random.Random(seed)
    canvas = Image.new("L", (CANVAS, CANVAS), 0)
    draw = ImageDraw.Draw(canvas)
    font = ImageFont.truetype(FONT, rng.randint(18, 24))
    draw.text((CANVAS // 2 + rng.randint(-1, 1), CANVAS // 2 + rng.randint(-1, 1)),
              str(digit), font=font, fill=255, anchor="mm")
    buffer = io.BytesIO()
    canvas.save(buffer, "PNG", optimize=True)
    return buffer.getvalue()


def build(name, layout):
    """layout: {"train": [counts per digit], "test": [counts per digit]} or {"flat": [...]}."""
    path = OUT / name
    seen = set()
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as archive:
        for split in (("flat",) if "flat" in layout else ("train", "test")):
            for label, count in enumerate(layout[split]):
                for index in range(count):
                    seed = (0 if split == "train" else 5000) + label * 100 + index
                    payload = render(label, seed)
                    while payload in seen:  # keep every file distinct so import dedupe stays a no-op
                        seed += 1000
                        payload = render(label, seed)
                    seen.add(payload)
                    folder = "" if split == "flat" else split + "/"
                    archive.writestr(f"{folder}{label}/{label}-{index:02d}.png", payload)
    total = sum(sum(counts) for counts in layout.values())
    print(f"{path.name}: {total} images")
    return path


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    build("handwritten-digits-train-test.zip", {"train": [6] * 10, "test": [2] * 10})
    build("handwritten-digits-flat.zip", {"flat": [4] * 10})
    build("handwritten-digits-min-20.zip", {"train": [1] * 10, "test": [1] * 10})

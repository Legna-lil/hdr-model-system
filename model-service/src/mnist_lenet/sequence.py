"""First version: one horizontal line of 1–8 digits separated by blank columns."""
import numpy as np
from PIL import Image


def split_digits(image):
    image = image.convert('RGBA')
    background = Image.new('RGBA', image.size, 'white')
    background.alpha_composite(image)
    pixels = np.asarray(background.convert('L'), dtype=np.float32)
    border = np.concatenate([pixels[0], pixels[-1], pixels[:, 0], pixels[:, -1]])
    ink = (255 - pixels if np.median(border) > 127 else pixels) > 40
    occupied = ink.any(axis=0)
    edges = np.diff(np.r_[False, occupied, False].astype(int))
    boxes = []
    for start, end in zip(np.where(edges == 1)[0], np.where(edges == -1)[0]):
        ys = np.where(ink[:, start:end].any(axis=1))[0]
        if ink[:, start:end].sum() < 6:
            continue
        top, bottom = int(ys[0]), int(ys[-1]) + 1
        if end - start > (bottom - top) * 1.5:
            raise ValueError('数字可能粘连，请单行书写并在数字之间留空隙')
        boxes.append([int(start), top, int(end), bottom])
    if not 1 <= len(boxes) <= 8:
        raise ValueError('请书写1–8个数字，单行排列并留有间隔')
    # Reject separated rows rather than concatenate them into a fictitious line.
    if max(b[1] for b in boxes) >= min(b[3] for b in boxes):
        raise ValueError('只支持单行数字，请保持数字在同一行')
    return boxes


def recognize_sequence(predictor, image, model_id):
    boxes = split_digits(image)
    rgba = image.convert('RGBA')
    background = Image.new('RGBA', image.size, 'white')
    background.alpha_composite(rgba)
    image = background.convert('L')
    pixels = np.asarray(image)
    border = np.concatenate([pixels[0], pixels[-1], pixels[:, 0], pixels[:, -1]])
    if np.median(border) <= 127:
        from PIL import ImageOps
        image = ImageOps.invert(image)
    digits = []
    for box in boxes:
        crop = image.crop(box)
        # A white margin makes polarity detection reliable for tightly cropped strokes.
        padded = Image.new('RGBA', (crop.width + 12, crop.height + 12), 'white')
        padded.alpha_composite(crop.convert('RGBA'), (6, 6))
        result = predictor.predict(padded)
        digits.append({**result, 'modelId': model_id, 'box': box})
    return {'text': ''.join(str(d['prediction']) for d in digits), 'digits': digits, 'modelId': model_id}

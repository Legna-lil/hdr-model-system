"""Find isolated digits on a two-dimensional canvas."""
from dataclasses import dataclass
import math

import numpy as np
from PIL import Image


@dataclass
class Component:
    left: int
    top: int
    right: int
    bottom: int
    spans: list

    @property
    def area(self):
        return sum(end - start for _, start, end in self.spans)

    def include(self, other):
        self.left = min(self.left, other.left)
        self.top = min(self.top, other.top)
        self.right = max(self.right, other.right)
        self.bottom = max(self.bottom, other.bottom)
        self.spans.extend(other.spans)


def _components(mask):
    parents, spans, previous = [], [], []

    def root(index):
        while parents[index] != index:
            parents[index] = parents[parents[index]]
            index = parents[index]
        return index

    for y, row in enumerate(mask):
        edges = np.flatnonzero(np.diff(np.r_[False, row, False])).tolist()
        current = []
        cursor = 0
        for start, end in zip(edges[::2], edges[1::2]):
            index = len(spans)
            spans.append((y, start, end))
            parents.append(index)
            current.append((start, end, index))
            while cursor < len(previous) and previous[cursor][1] < start:
                cursor += 1
            for offset in range(cursor, len(previous)):
                before_start, _, before_index = previous[offset]
                if before_start > end:
                    break
                parents[root(index)] = root(before_index)
        previous = current

    found = {}
    for index, (y, start, end) in enumerate(spans):
        key = root(index)
        group = found.get(key)
        if group is None:
            found[key] = Component(start, y, end, y + 1, [(y, start, end)])
        else:
            group.left = min(group.left, start)
            group.right = max(group.right, end)
            group.bottom = y + 1
            group.spans.append((y, start, end))
    return found.values()


def _nearby_fragments(a, b):
    overlap_x = min(a.right, b.right) - max(a.left, b.left)
    overlap_y = min(a.bottom, b.bottom) - max(a.top, b.top)
    narrow = min(a.right - a.left, b.right - b.left)
    short = min(a.bottom - a.top, b.bottom - b.top)
    tall = max(a.bottom - a.top, b.bottom - b.top)
    # Only join close, unequal fragments. Two similar-sized digits can sit close together.
    small, large = sorted((a.area, b.area))
    if small > large * .45:
        return False
    gap = max(2, tall * .12)
    return ((overlap_x >= narrow * .55 and overlap_y >= -gap)
            or (overlap_y >= short * .55 and overlap_x >= -gap))


def _reading_order(boxes):
    rows = []
    for box in sorted(boxes, key=lambda c: ((c.top + c.bottom) / 2, c.left)):
        for line in rows:
            anchor = line[0]
            overlap = min(anchor.bottom, box.bottom) - max(anchor.top, box.top)
            if overlap >= .35 * min(anchor.bottom - anchor.top, box.bottom - box.top):
                line.append(box)
                break
        else:
            rows.append([box])
    return [box for line in rows for box in sorted(line, key=lambda c: c.left)]


def recognize_scattered(predictor, image, model_id):
    # Bound segmentation work; convert boxes back to the submitted image's pixel coordinates.
    width, height = image.size
    image = image.convert('RGBA')
    image.thumbnail((768, 768), Image.Resampling.LANCZOS)
    background = Image.new('RGBA', image.size, 'white')
    background.alpha_composite(image)
    pixels = np.asarray(background.convert('L'))
    border = np.r_[pixels[0], pixels[-1], pixels[:, 0], pixels[:, -1]]
    ink = 255 - pixels if np.median(border) > 127 else pixels
    min_area = max(6, round(ink.size * .000015))
    components = [box for box in _components(ink > 40) if box.area >= min_area]
    if len(components) > 64:
        raise ValueError('检测到过多笔画区域，请使用干净背景并让数字之间留空')
    merged = []
    for fragment in sorted(components, key=lambda box: -box.area):
        parent = next((box for box in merged if _nearby_fragments(box, fragment)), None)
        if parent is None:
            merged.append(fragment)
        else:
            parent.include(fragment)
    if not 1 <= len(merged) <= 8:
        raise ValueError('请提供 1–8 个彼此分开的手写数字')
    sx, sy = width / image.width, height / image.height
    digits = []
    for box in _reading_order(merged):
        # Exclude strokes of other digits, even if their rectangles overlap.
        crop = np.full((box.bottom - box.top + 12, box.right - box.left + 12), 255, dtype=np.uint8)
        for y, start, end in box.spans:
            crop[y - box.top + 6, start - box.left + 6:end - box.left + 6] = 255 - ink[y, start:end]
        result = predictor.predict(Image.fromarray(crop))
        pixels_box = [math.floor(box.left * sx), math.floor(box.top * sy),
                      min(width, math.ceil(box.right * sx)), min(height, math.ceil(box.bottom * sy))]
        digits.append({**result, 'modelId': model_id, 'box': pixels_box})
    return {'text': ''.join(str(d['prediction']) for d in digits), 'digits': digits, 'modelId': model_id}

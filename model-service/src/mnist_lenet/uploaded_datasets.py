"""Validate uploaded ZIPs and manage custom datasets as 0–9 image folders."""
import base64
import hashlib
import io
import json
import os
from datetime import datetime, timezone
from pathlib import Path
import random
import re
import secrets
import shutil
import stat
import tempfile
import threading
import zipfile
import zlib

import numpy as np
from PIL import Image
import torch
from torch.utils.data import DataLoader, TensorDataset

ROOT = Path(__file__).resolve().parents[2]
DATASET_ID = re.compile(r"custom_[0-9a-f]{32}")
MAX_ZIP = 10 * 1024 * 1024
MAX_UNPACKED = 80 * 1024 * 1024
MAX_ITEMS = 4000
MAX_IMAGE_BYTES = 2 * 1024 * 1024
MAX_PAGE_SIZE = 200
MAX_BATCH = 200
MIN_TOTAL = 20
CANVAS = 28
LABELS = tuple(str(digit) for digit in range(10))
SPLITS = ("train", "validation")
SPLIT_FILES = {"train": "train.npz", "validation": "validation.npz"}
# Public split names used by the management UI; "test" is the held-out validation split.
SPLIT_ALIASES = {"train": "train", "test": "validation", "validation": "validation"}
IMAGES_DIR = "images"
IMAGE_NAME = re.compile(r"[0-9a-f]{16}\.png")
# The dataset standard is one 28×28 8-bit grayscale PNG per single digit.
IMAGE_FORMATS = {".png": "PNG"}
# Image mutations and rebuilds must not interleave; RLock keeps mutation → rebuild reentrant.
_lock = threading.RLock()


class DatasetLimitError(ValueError):
    pass


class DatasetNotFound(ValueError):
    pass


def upload_root():
    return Path(os.environ.get("HDR_DATASETS_ROOT", ROOT / ".runtime/uploaded-datasets")).resolve()


def read_manifest(folder):
    try:
        manifest = json.loads((folder / "index.json").read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    if (isinstance(manifest, dict) and type(manifest.get("ownerId")) is int
            and isinstance(manifest.get("metadata"), dict)):
        return manifest
    return None


def _now():
    return datetime.now(timezone.utc).astimezone().replace(microsecond=0).isoformat()


def _image_name(pixels):
    array = np.ascontiguousarray(np.asarray(pixels, dtype=np.uint8))
    return hashlib.sha256(array.tobytes()).hexdigest()[:16] + ".png"


def _png_bytes(pixels):
    output = io.BytesIO()
    Image.fromarray(np.ascontiguousarray(np.asarray(pixels, dtype=np.uint8))).save(output, "PNG")
    return output.getvalue()


def _zip_file_entries(archive):
    entries = archive.infolist()
    if len(entries) > MAX_ITEMS or sum(entry.file_size for entry in entries) > MAX_UNPACKED:
        raise DatasetLimitError("ZIP 最多 4000 个条目，解压后的总大小不超过 80 MiB")
    files, seen = [], set()
    for entry in entries:
        name = entry.orig_filename
        parts = tuple(name.removesuffix("/").split("/"))
        # Paths are inspected only. Image bytes are read directly and never extracted.
        if (len(name) > 240 or "\\" in name or ":" in name or any(ord(ch) < 32 for ch in name)
                or any(part in ("", ".", "..") for part in parts)):
            raise ValueError("ZIP 包含不合法的文件路径")
        kind = stat.S_IFMT(entry.external_attr >> 16)
        if kind not in (0, stat.S_IFDIR, stat.S_IFREG) or bool(entry.flag_bits & 1):
            raise ValueError("ZIP 只允许普通文件和目录，且不能加密")
        if parts[0] == "__MACOSX" or parts[-1] in (".DS_Store", "Thumbs.db", "desktop.ini"):
            continue
        key = "/".join(parts).casefold()
        if key in seen:
            raise ValueError(f"ZIP 中有重名条目：{name}")
        seen.add(key)
        if not entry.is_dir():
            files.append((parts, entry))
    if not files:
        raise ValueError("ZIP 中没有图片文件")
    return files


def _image_entries(archive):
    """Yield (split, label, entry, image_format); split is None for a flat 0–9 layout."""
    files = _zip_file_entries(archive)
    firsts = {parts[0] for parts, _ in files}
    known = set(LABELS) | {"train", "test"}
    wrapper = ()
    if not firsts <= known:
        if len(firsts) != 1:
            raise ValueError("目录结构应为 0–9，或 train/test 下再分 0–9，最多允许一层外部文件夹")
        wrapper = (next(iter(firsts)),)
    rows = []
    for parts, entry in files:
        if wrapper and parts[:1] != wrapper:
            raise ValueError("ZIP 中的图片必须位于同一个外层文件夹下")
        tail = parts[len(wrapper):]
        if len(tail) not in (2, 3):
            raise ValueError(f"图片路径层级不正确：{entry.filename}")
        rows.append((tail, entry))
    split_heads = {tail[0] for tail, _ in rows if len(tail) == 3}
    label_heads = {tail[0] for tail, _ in rows if len(tail) == 2}
    if split_heads and label_heads:
        raise ValueError("数据集不能同时混用 train/test 划分与顶层 0–9 目录")
    if split_heads and split_heads != {"train", "test"}:
        raise ValueError("显式划分必须同时包含 train 和 test 目录")
    for tail, entry in rows:
        if len(tail) == 3:
            split, label = tail[0], tail[1]
            if split not in ("train", "test"):
                raise ValueError(f"划分目录必须是 train 或 test：{entry.filename}")
        else:
            split, label = None, tail[0]
        if label not in LABELS:
            raise ValueError(f"图片必须放在 0–9 对应的类别目录：{entry.filename}")
        suffix = Path(tail[-1]).suffix.lower()
        if suffix not in IMAGE_FORMATS:
            raise ValueError(f"仅支持 28×28 灰度 PNG 图片：{entry.filename}")
        yield split, int(label), entry, IMAGE_FORMATS[suffix]


def dataset_pixels(image):
    """Validate the canonical dataset image and return its 8-bit pixels without any resampling.

    The canonical format is a 28×28 grayscale PNG with a bright digit on a dark background.
    White-background images are inverted losslessly; anything else is rejected.
    """
    if image.format != "PNG":
        raise ValueError("仅支持 PNG 图片")
    if image.size != (CANVAS, CANVAS):
        raise ValueError(f"图片必须是 {CANVAS}×{CANVAS} 像素（当前 {image.width}×{image.height}）")
    if image.mode not in ("L", "1"):
        raise ValueError("图片必须是 8 位灰度 PNG（RGB/RGBA/调色板都不接受）")
    if getattr(image, "n_frames", 1) != 1:
        raise ValueError("图片必须是单帧")
    pixels = np.asarray(image.convert("L"), dtype=np.uint8)
    border = np.concatenate((pixels[0], pixels[-1], pixels[:, 0], pixels[:, -1]))
    if float(np.median(border)) > 127:
        pixels = 255 - pixels
    if int(pixels.max()) - int(pixels.min()) < 16:
        raise ValueError("图片为空白，请书写一个数字")
    return pixels


def _read_samples(archive):
    entries = list(_image_entries(archive))
    mode = "split" if entries[0][0] is not None else "flat"
    groups = ({"train": [dict() for _ in LABELS], "test": [dict() for _ in LABELS]}
              if mode == "split" else {"all": [dict() for _ in LABELS]})
    seen_at = {}
    duplicate_count = 0
    for split, label, entry, image_format in entries:
        group = split or "all"
        try:
            raw = archive.read(entry)
            with Image.open(io.BytesIO(raw), formats=(image_format,)) as image:
                pixels = dataset_pixels(image)
        except (OSError, SyntaxError, RuntimeError, NotImplementedError, Image.DecompressionBombError,
                zipfile.BadZipFile, zlib.error):
            raise ValueError(f"无法读取图片：{entry.filename}") from None
        except ValueError as error:
            raise ValueError(f"{entry.filename}：{error}") from None
        digest = hashlib.sha256(np.ascontiguousarray(pixels).tobytes()).digest()
        previous = seen_at.setdefault(digest, (label, group))
        if previous[0] != label:
            raise ValueError(f"标签冲突：{entry.filename} 与类别 {previous[0]} 中的图片内容相同")
        if previous[1] != group:
            raise ValueError(f"同一张图片不能同时出现在训练集和测试集：{entry.filename}")
        if digest in groups[group][label]:
            duplicate_count += 1
        else:
            groups[group][label][digest] = pixels
    return mode, groups, duplicate_count


def _flatten(classes):
    return [(group[key], label) for label, group in enumerate(classes) for key in sorted(group)]


def _auto_split(classes):
    """80/20 per class; a single-image class goes to train and a two-image class keeps one each."""
    train, test = [], []
    rng = random.Random(42)
    for label, group in enumerate(classes):
        keys = sorted(group)
        rng.shuffle(keys)
        count = len(keys)
        test_count = 0 if count < 2 else min(count - 1, max(1, round(count * 0.2)))
        test.extend((group[key], label) for key in keys[:test_count])
        train.extend((group[key], label) for key in keys[test_count:])
    return train, test


def _fingerprint(train, test):
    digest = hashlib.sha256()
    for split, items in (("train", train), ("validation", test)):
        for image, label in sorted(items, key=lambda item: (item[1], _image_name(item[0]))):
            digest.update(f"{split}/{label}/{_image_name(image)}\n".encode("utf-8"))
    return digest.hexdigest()[:16]


def _validate_splits(train, test):
    total = len(train) + len(test)
    if total < MIN_TOTAL:
        raise ValueError(f"数据集至少需要 {MIN_TOTAL} 张不同的有效图片（当前 {total} 张）")
    counts = [0] * 10
    for _, label in train + test:
        counts[label] += 1
    missing = [str(label) for label, count in enumerate(counts) if count == 0]
    if missing:
        raise ValueError("缺少数字 " + "、".join(missing) + " 的样本")
    train_counts = [0] * 10
    for _, label in train:
        train_counts[label] += 1
    missing_train = [str(label) for label, count in enumerate(train_counts) if count == 0]
    if missing_train:
        raise ValueError("训练集缺少数字 " + "、".join(missing_train) + " 的样本")
    if not test:
        raise ValueError("测试集不能为空")


def _arrays(split):
    images, labels = zip(*split)
    return np.stack([np.asarray(image) for image in images]), np.asarray(labels, dtype=np.int64)


def _write_arrays(root, split, images, labels):
    for image, label in zip(images, labels):
        folder = root / split / str(int(label))
        folder.mkdir(parents=True, exist_ok=True)
        (folder / _image_name(image)).write_bytes(_png_bytes(image))


def _publish(folder, manifest, train, validation):
    if (read_manifest(folder) or {}).get("metadata") == manifest["metadata"] \
            and all((folder / path).is_file() for path in SPLIT_FILES.values()) \
            and (folder / IMAGES_DIR).is_dir():
        return
    folder.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=folder.parent, prefix=".import-") as temporary:
        staging = Path(temporary) / "dataset"
        staging.mkdir()
        for split, arrays in (("train", train), ("validation", validation)):
            _write_arrays(staging / IMAGES_DIR, split, arrays[0], arrays[1])
            np.savez_compressed(staging / SPLIT_FILES[split], images=arrays[0], labels=arrays[1])
        (staging / "index.json").write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
        try:
            staging.rename(folder)
        except OSError:
            # Concurrent confirmation may already have published this same version.
            if (read_manifest(folder) or {}).get("metadata") != manifest["metadata"] \
                    or not all((folder / f).is_file() for f in SPLIT_FILES.values()):
                raise


def import_dataset(file, name, owner_id, validate_only):
    name = name.strip()
    if not 1 <= len(name) <= 64 or any(ord(ch) < 32 for ch in name):
        raise ValueError("数据集名称须为 1–64 字符，不能包含控制字符")
    file.seek(0, io.SEEK_END)
    if file.tell() > MAX_ZIP:
        raise DatasetLimitError("ZIP 不能超过 10 MiB")
    file.seek(0)
    try:
        with zipfile.ZipFile(file) as archive:
            mode, groups, duplicates = _read_samples(archive)
    except (zipfile.BadZipFile, UnicodeError, OSError):
        raise ValueError("无法读取 ZIP，请重新压缩数据集") from None
    if mode == "split":
        train, validation, split_mode = _flatten(groups["train"]), _flatten(groups["test"]), "explicit"
    else:
        train, validation = _auto_split(groups["all"])
        split_mode = "auto"
    _validate_splits(train, validation)
    previews = []
    for label in range(10):
        sample = next((image for image, digit in train + validation if digit == label), None)
        if sample is None:
            continue
        previews.append({"label": label, "pngBase64": base64.b64encode(_png_bytes(sample)).decode("ascii")})
    version = _fingerprint(train, validation)
    class_counts = [0] * 10
    for _, label in train + validation:
        class_counts[label] += 1
    summary = {"datasetId": None, "name": name, "datasetVersion": version, "splitMode": split_mode,
               "classCounts": class_counts, "trainCount": len(train),
               "validationCount": len(validation), "duplicateCount": duplicates}
    if not validate_only:
        path_key = hashlib.sha256(json.dumps([owner_id, name, version]).encode("utf-8")).hexdigest()
        summary["datasetId"] = "custom_" + path_key[:32]
        train_data, validation_data = _arrays(train), _arrays(validation)
        pixels = train_data[0].astype(np.float64) / 255
        metadata = {key: value for key, value in summary.items() if key != "duplicateCount"}
        metadata.update(source="upload", taskType="digit_classification", inputShape=[1, 28, 28], numClasses=10,
                        description="网页导入的手写数字图片",
                        classNames=list(LABELS), supportedSplits=list(SPLIT_FILES),
                        trainable=True, reasons=[],
                        normalization={"mean": [float(pixels.mean())], "std": [float(pixels.std())]},
                        preprocessing={"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"})
        with _lock:
            _publish(upload_root() / summary["datasetId"],
                     {"ownerId": owner_id, "metadata": metadata, "updatedAt": _now()},
                     train_data, validation_data)
    return {**summary, "previews": previews}


def build_uploaded_dataloaders(cfg):
    data = cfg["data"]
    root = Path(data["cache_dir"])

    def load_split(split, batch_size, shuffle=False):
        with np.load(root / SPLIT_FILES[split], allow_pickle=False) as pack:
            images = torch.from_numpy(pack["images"]).unsqueeze(1).float().div_(255)
            labels = torch.from_numpy(pack["labels"])
        images.sub_(data["normalize_mean"]).div_(data["normalize_std"])
        return DataLoader(TensorDataset(images, labels), batch_size=batch_size, shuffle=shuffle)

    return (load_split("train", data["batch_size"], shuffle=True),
            load_split("validation", data["test_batch_size"]))


# ---------------------------------------------------------------- image folders

def split_dir(folder, split):
    return folder / IMAGES_DIR / split


def _canonical_split(split):
    if not isinstance(split, str) or split not in SPLIT_ALIASES:
        raise ValueError("划分必须是 train 或 test")
    return SPLIT_ALIASES[split]


def _dataset_folder(dataset_id):
    if not isinstance(dataset_id, str) or not DATASET_ID.fullmatch(dataset_id):
        raise ValueError("数据集 ID 不合法")
    folder = upload_root() / dataset_id
    if read_manifest(folder) is None:
        raise DatasetNotFound("数据集不存在")
    return folder


def ensure_images(folder):
    """Materialize 0–9 image folders from the npz packs of datasets imported before this layout."""
    if (folder / IMAGES_DIR).is_dir():
        return
    if not all((folder / name).is_file() for name in SPLIT_FILES.values()):
        raise ValueError("数据集文件不完整，无法读取图片")
    staging = folder / ".images-staging"
    shutil.rmtree(staging, ignore_errors=True)
    for split, filename in SPLIT_FILES.items():
        with np.load(folder / filename, allow_pickle=False) as pack:
            _write_arrays(staging, split, pack["images"], pack["labels"])
    try:
        staging.rename(folder / IMAGES_DIR)
    except OSError:
        if not (folder / IMAGES_DIR).is_dir():
            raise
        shutil.rmtree(staging, ignore_errors=True)


def _split_paths(folder, split):
    base = split_dir(folder, split)
    return {label: sorted((base / str(label)).glob("*.png")) for label in range(10)}


def _split_counts(folder):
    return {split: [len(paths) for _, paths in sorted(_split_paths(folder, split).items())]
            for split in SPLITS}


def dataset_state(counts):
    """Training needs 20 images overall, every digit present, ten classes in train and a non-empty test."""
    train, validation = counts["train"], counts["validation"]
    total = sum(train) + sum(validation)
    if total == 0:
        return {"total": 0, "trainable": False, "reasons": ["数据集为空"]}
    per_class = [train[index] + validation[index] for index in range(10)]
    reasons = []
    if total < MIN_TOTAL:
        reasons.append(f"至少需要 {MIN_TOTAL} 张图片（当前 {total} 张）")
    missing = [str(index) for index, count in enumerate(per_class) if count == 0]
    if missing:
        reasons.append("缺少数字 " + "、".join(missing))
    missing_train = [str(index) for index, count in enumerate(train) if count == 0]
    if missing_train:
        reasons.append("训练集缺少数字 " + "、".join(missing_train))
    if sum(validation) == 0:
        reasons.append("测试集为空")
    return {"total": total, "trainable": not reasons, "reasons": reasons}


def _read_split_arrays(folder, split, require_all_classes=False):
    paths = _split_paths(folder, split)
    images, labels = [], []
    for label, files in paths.items():
        if not files and require_all_classes:
            raise ValueError(f"类别 {label} 在训练集中至少需要 1 张图片")
        for path in files:
            with Image.open(path) as image:
                if image.format != "PNG" or image.size != (28, 28) or image.mode != "L":
                    raise ValueError(f"{path.name} 不是 28×28 灰度 PNG")
                array = np.asarray(image, dtype=np.uint8).copy()
            images.append(array)
            labels.append(label)
    if not images:
        raise ValueError("该划分中没有图片")
    return np.stack(images), np.asarray(labels, dtype=np.int64)


def _version(folder):
    digest = hashlib.sha256()
    for split in SPLITS:
        for label, files in sorted(_split_paths(folder, split).items()):
            for path in files:
                digest.update(f"{split}/{label}/{path.name}\n".encode("utf-8"))
    return digest.hexdigest()[:16]


def _write_pack(path, images, labels):
    temporary = path.with_name(path.name + ".tmp")
    with temporary.open("wb") as handle:
        np.savez_compressed(handle, images=images, labels=labels)
    os.replace(temporary, path)


def _write_index(folder, manifest):
    temporary = folder / "index.json.tmp"
    temporary.write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
    os.replace(temporary, folder / "index.json")


def rebuild(folder):
    """Regenerate npz packs, counters, normalization and version; drop stale packs while not trainable."""
    with _lock:
        manifest = read_manifest(folder)
        if manifest is None:
            raise DatasetNotFound("数据集不存在")
        counts = _split_counts(folder)
        state = dataset_state(counts)
        metadata = manifest["metadata"]
        metadata.update(
            datasetVersion=_version(folder),
            trainCount=sum(counts["train"]),
            validationCount=sum(counts["validation"]),
            classCounts=[counts["train"][index] + counts["validation"][index] for index in range(10)],
            trainable=state["trainable"],
            reasons=state["reasons"],
        )
        if state["trainable"]:
            train_images, train_labels = _read_split_arrays(folder, "train", require_all_classes=True)
            validation_images, validation_labels = _read_split_arrays(folder, "validation")
            pixels = train_images.astype(np.float64) / 255
            metadata["normalization"] = {"mean": [float(pixels.mean())], "std": [float(pixels.std())]}
            _write_pack(folder / SPLIT_FILES["train"], train_images, train_labels)
            _write_pack(folder / SPLIT_FILES["validation"], validation_images, validation_labels)
        else:
            for filename in SPLIT_FILES.values():
                target = folder / filename
                if target.exists():
                    target.unlink()
        manifest["updatedAt"] = _now()
        _write_index(folder, manifest)
        return manifest


def _summary(folder):
    manifest = read_manifest(folder)
    counts = _split_counts(folder)
    metadata = manifest["metadata"]
    return {
        "datasetId": folder.name,
        "name": metadata.get("name") or folder.name,
        "ownerId": manifest["ownerId"],
        "datasetVersion": metadata.get("datasetVersion"),
        "splitMode": metadata.get("splitMode", "unset"),
        "trainCount": sum(counts["train"]),
        "validationCount": sum(counts["validation"]),
        "trainClassCounts": counts["train"],
        "validationClassCounts": counts["validation"],
        "imageCount": sum(counts["train"]) + sum(counts["validation"]),
        "trainable": bool(metadata.get("trainable", False)),
        "reasons": list(metadata.get("reasons") or []),
        "updatedAt": manifest.get("updatedAt"),
    }


def list_datasets():
    with _lock:
        summaries = []
        root = upload_root()
        if not root.is_dir():
            return summaries
        for folder in sorted(root.glob("custom_*")):
            if not folder.is_dir() or not DATASET_ID.fullmatch(folder.name) or read_manifest(folder) is None:
                continue
            ensure_images(folder)
            summaries.append(_summary(folder))
        summaries.sort(key=lambda item: item.get("updatedAt") or "", reverse=True)
        return summaries


def create_dataset(name, owner_id):
    """Create an empty custom dataset that the admin page can fill later."""
    name = name.strip()
    if not 1 <= len(name) <= 64 or any(ord(ch) < 32 for ch in name):
        raise ValueError("数据集名称须为 1–64 字符，不能包含控制字符")
    with _lock:
        root = upload_root()
        root.mkdir(parents=True, exist_ok=True)
        for folder in root.glob("custom_*"):
            manifest = read_manifest(folder)
            if manifest and manifest["metadata"].get("name") == name:
                raise ValueError("已存在同名数据集，请换一个名称")
        dataset_id = "custom_" + secrets.token_hex(16)
        metadata = {
            "datasetId": dataset_id, "name": name, "datasetVersion": "empty", "splitMode": "unset",
            "classCounts": [0] * 10, "trainCount": 0, "validationCount": 0,
            "trainable": False, "reasons": ["数据集为空"],
            "source": "upload", "taskType": "digit_classification", "inputShape": [1, 28, 28],
            "numClasses": 10, "classNames": list(LABELS), "supportedSplits": list(SPLIT_FILES),
            "description": "管理员创建的自定义手写数字数据集",
            "normalization": {"mean": [0.1307], "std": [0.3081]},
            "preprocessing": {"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"},
        }
        staging = root / (".create-" + dataset_id)
        shutil.rmtree(staging, ignore_errors=True)
        for split in SPLITS:
            for label in range(10):
                (staging / IMAGES_DIR / split / str(label)).mkdir(parents=True)
        (staging / "index.json").write_text(json.dumps(
            {"ownerId": owner_id, "metadata": metadata, "updatedAt": _now()}, ensure_ascii=False), encoding="utf-8")
        staging.rename(root / dataset_id)
        return _summary(root / dataset_id)


def image_page(dataset_id, split, page, size, label="all"):
    with _lock:
        folder = _dataset_folder(dataset_id)
        ensure_images(folder)
        canonical = _canonical_split(split)
        if type(page) is not int or page < 1:
            raise ValueError("page 必须为 ≥ 1 的整数")
        if type(size) is not int or not 1 <= size <= MAX_PAGE_SIZE:
            raise ValueError(f"size 必须为 1–{MAX_PAGE_SIZE} 的整数")
        label_filter = None
        if label not in (None, "", "all"):
            try:
                label_filter = int(label)
            except (TypeError, ValueError):
                raise ValueError("label 必须是 0–9 或 all") from None
            if not 0 <= label_filter <= 9:
                raise ValueError("label 必须是 0–9 或 all")
        paths = _split_paths(folder, canonical)
        selection = [(digit, path) for digit in (range(10) if label_filter is None else (label_filter,))
                     for path in paths[digit]]
        start = (page - 1) * size
        items = [{
            "name": path.name,
            "label": digit,
            "size": path.stat().st_size,
            "thumbnailBase64": base64.b64encode(path.read_bytes()).decode("ascii"),
        } for digit, path in selection[start:start + size]]
        return {
            "datasetId": folder.name,
            "split": split,
            "page": page,
            "size": size,
            "total": len(selection),
            "classCounts": [len(paths[digit]) for digit in range(10)],
            "items": items,
        }


def _read_upload(upload):
    suffix = Path(upload.filename or "").suffix.lower()
    if suffix not in IMAGE_FORMATS:
        raise ValueError(f"仅支持 28×28 灰度 PNG 图片：{upload.filename or '未命名文件'}")
    raw = upload.file.read(MAX_IMAGE_BYTES + 1)
    if len(raw) > MAX_IMAGE_BYTES:
        raise DatasetLimitError("单张图片不能超过 2 MiB")
    if not raw:
        raise ValueError(f"图片文件为空：{upload.filename}")
    try:
        with Image.open(io.BytesIO(raw), formats=(IMAGE_FORMATS[suffix],)) as image:
            pixels = dataset_pixels(image)
    except (OSError, SyntaxError, RuntimeError, NotImplementedError, Image.DecompressionBombError):
        raise ValueError(f"无法读取图片：{upload.filename}") from None
    except ValueError as error:
        raise ValueError(f"{upload.filename}：{error}") from None
    return pixels


def add_images(dataset_id, split, label, uploads):
    with _lock:
        folder = _dataset_folder(dataset_id)
        ensure_images(folder)
        canonical = _canonical_split(split)
        if type(label) is not int or not 0 <= label <= 9:
            raise ValueError("label 必须是 0–9 的整数")
        if not uploads:
            raise ValueError("请至少选择一张图片")
        if len(uploads) > MAX_BATCH:
            raise ValueError(f"一次最多添加 {MAX_BATCH} 张图片")
        owners = {}
        for current in SPLITS:
            for digit, files in _split_paths(folder, current).items():
                for path in files:
                    owners[path.name] = digit
        prepared, seen, duplicates = [], set(), 0
        for upload in uploads:
            pixels = _read_upload(upload)
            name = _image_name(pixels)
            if name in owners and owners[name] != label:
                raise ValueError(f"标签冲突：{upload.filename} 与类别 {owners[name]} 中的图片内容相同")
            if name in owners or name in seen:
                duplicates += 1
                continue
            seen.add(name)
            prepared.append((name, pixels))
        if len(owners) + len(prepared) > MAX_ITEMS:
            raise DatasetLimitError(f"单个数据集最多 {MAX_ITEMS} 张图片")
        for name, pixels in prepared:
            target = split_dir(folder, canonical) / str(label)
            target.mkdir(parents=True, exist_ok=True)
            (target / name).write_bytes(_png_bytes(pixels))
        manifest = rebuild(folder) if prepared else read_manifest(folder)
        metadata = manifest["metadata"]
        return {"added": len(prepared), "duplicates": duplicates,
                "trainCount": metadata["trainCount"], "validationCount": metadata["validationCount"],
                "trainable": metadata.get("trainable", False), "reasons": metadata.get("reasons") or []}


def delete_images(dataset_id, split, names):
    with _lock:
        folder = _dataset_folder(dataset_id)
        ensure_images(folder)
        canonical = _canonical_split(split)
        if not isinstance(names, (list, tuple)) or not names:
            raise ValueError("请选择要删除的图片")
        if len(names) > MAX_BATCH:
            raise ValueError(f"一次最多删除 {MAX_BATCH} 张图片")
        known = {path.name: (digit, path)
                 for digit, files in _split_paths(folder, canonical).items() for path in files}
        targets = {}
        for name in names:
            if not isinstance(name, str) or not IMAGE_NAME.fullmatch(name):
                raise ValueError(f"图片名称不合法：{name}")
            if name not in known:
                raise ValueError(f"图片不存在：{name}")
            targets[name] = known[name]
        for _, path in targets.values():
            path.unlink()
        manifest = rebuild(folder)
        metadata = manifest["metadata"]
        return {"deleted": len(targets),
                "trainCount": metadata["trainCount"], "validationCount": metadata["validationCount"],
                "trainable": metadata.get("trainable", False), "reasons": metadata.get("reasons") or []}

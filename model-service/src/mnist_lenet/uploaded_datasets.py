"""Validate image ZIPs and publish immutable, account-owned training data locally."""
import base64
import hashlib
import io
import json
import os
from pathlib import Path
import random
import re
import stat
import tempfile
import zipfile
import zlib

import numpy as np
from PIL import Image, ImageOps
import torch
from torch.utils.data import DataLoader, TensorDataset

from .inference import centered_digit

ROOT = Path(__file__).resolve().parents[2]
DATASET_ID = re.compile(r"custom_[0-9a-f]{32}")
MAX_ZIP = 10 * 1024 * 1024
MAX_UNPACKED = 80 * 1024 * 1024
MAX_ITEMS = 4000
MAX_PIXELS = 100_000_000
LABELS = tuple(str(digit) for digit in range(10))
SPLIT_FILES = {"train": "train.npz", "validation": "validation.npz"}
IMAGE_FORMATS = {".png": "PNG", ".jpg": "JPEG", ".jpeg": "JPEG"}


class DatasetLimitError(ValueError):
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


def _image_entries(archive):
    entries = archive.infolist()
    if len(entries) > MAX_ITEMS or sum(entry.file_size for entry in entries) > MAX_UNPACKED:
        raise DatasetLimitError("ZIP 最多 4000 个条目，解压后的总大小不超过 80 MiB")
    images, directories, seen = [], [], set()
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
        if entry.is_dir():
            directories.append(parts)
        else:
            images.append((parts, entry))

    wrapped = bool(images) and all(len(parts) == 3 and parts[0] == images[0][0][0] for parts, _ in images)
    wrapper = images[0][0][:1] if wrapped else ()
    for directory in directories:
        relative = directory[len(wrapper):]
        if images and (directory[:len(wrapper)] != wrapper
                       or (relative and (len(relative) != 1 or relative[0] not in LABELS))):
            raise ValueError("目录结构应为 0–9 个类别目录，最多允许一层外部文件夹")
    for parts, entry in images:
        relative = parts[len(wrapper):]
        if len(relative) != 2 or relative[0] not in LABELS:
            raise ValueError(f"图片必须放在 0–9 对应的类别目录：{entry.filename}")
        suffix = Path(relative[1]).suffix.lower()
        if suffix not in IMAGE_FORMATS:
            raise ValueError(f"仅支持 PNG 和 JPEG 图片：{entry.filename}")
        yield int(relative[0]), entry, IMAGE_FORMATS[suffix]


def _read_samples(archive):
    samples = [dict() for _ in LABELS]
    labels_by_digest = {}
    duplicate_count = pixels = 0
    for label, entry, image_format in _image_entries(archive):
        try:
            raw = archive.read(entry)
            with Image.open(io.BytesIO(raw), formats=(image_format,)) as image:
                if max(image.size) > 1024 or getattr(image, "n_frames", 1) != 1:
                    raise ValueError("每张图片宽高不超过 1024 像素，且必须是单帧")
                pixels += image.width * image.height
                if pixels > MAX_PIXELS:
                    raise DatasetLimitError("图片总像素数超过 1 亿，请缩小图片后重试")
                normalized = centered_digit(ImageOps.exif_transpose(image))
        except DatasetLimitError:
            raise
        except (OSError, SyntaxError, RuntimeError, NotImplementedError, Image.DecompressionBombError,
                zipfile.BadZipFile, zlib.error):
            raise ValueError(f"无法读取图片：{entry.filename}") from None
        except ValueError as error:
            raise ValueError(f"{entry.filename}：{error}") from None
        digest = hashlib.sha256(normalized.tobytes()).digest()
        previous = labels_by_digest.setdefault(digest, label)
        if previous != label:
            raise ValueError(f"标签冲突：{entry.filename} 与类别 {previous} 中的图片内容相同")
        if digest in samples[label]:
            duplicate_count += 1
        else:
            samples[label][digest] = normalized
    missing = [f"类别 {label}" for label, group in enumerate(samples) if len(group) < 2]
    if missing:
        raise ValueError(f"{'、'.join(missing)}缺少样本，每类至少需要 2 张不同的有效图片")
    return samples, duplicate_count


def _split_samples(samples):
    train, validation, previews = [], [], []
    fingerprint = hashlib.sha256(b"hdr-digit-zip-v1")
    rng = random.Random(42)
    for label, group in enumerate(samples):
        keys = sorted(group)
        fingerprint.update(bytes((label,)) + len(keys).to_bytes(4, "big") + b"".join(keys))
        rng.shuffle(keys)
        validation_count = max(1, round(len(keys) * 0.2))
        validation.extend((group[key], label) for key in keys[:validation_count])
        train.extend((group[key], label) for key in keys[validation_count:])
        sample = io.BytesIO()
        group[keys[0]].save(sample, "PNG")
        previews.append({"label": label, "pngBase64": base64.b64encode(sample.getvalue()).decode("ascii")})
    return train, validation, previews, fingerprint.hexdigest()


def _arrays(split):
    images, labels = zip(*split)
    return np.stack([np.asarray(image) for image in images]), np.asarray(labels, dtype=np.int64)


def _publish(folder, manifest, train, validation):
    if read_manifest(folder) == manifest and all((folder / path).is_file() for path in SPLIT_FILES.values()):
        return
    folder.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=folder.parent, prefix=".import-") as temporary:
        staging = Path(temporary) / "dataset"
        staging.mkdir()
        for split, arrays in (("train", train), ("validation", validation)):
            np.savez_compressed(staging / SPLIT_FILES[split], images=arrays[0], labels=arrays[1])
        (staging / "index.json").write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
        try:
            staging.rename(folder)
        except OSError:
            # Concurrent confirmation may already have published this same version.
            if read_manifest(folder) != manifest or not all((folder / f).is_file() for f in SPLIT_FILES.values()):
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
            samples, duplicates = _read_samples(archive)
    except (zipfile.BadZipFile, UnicodeError, OSError):
        raise ValueError("无法读取 ZIP，请重新压缩数据集") from None
    train, validation, previews, digest = _split_samples(samples)
    summary = {"datasetId": None, "name": name, "datasetVersion": digest[:16],
               "classCounts": [len(group) for group in samples], "trainCount": len(train),
               "validationCount": len(validation), "duplicateCount": duplicates}
    if not validate_only:
        path_key = hashlib.sha256(json.dumps([owner_id, name, digest]).encode("utf-8")).hexdigest()
        summary["datasetId"] = "custom_" + path_key[:32]
        train_data, validation_data = _arrays(train), _arrays(validation)
        pixels = train_data[0].astype(np.float64) / 255
        metadata = {key: value for key, value in summary.items() if key != "duplicateCount"}
        metadata.update(source="upload", taskType="digit_classification", inputShape=[1, 28, 28], numClasses=10,
                        description="当前账号上传的手写数字图片",
                        classNames=list(LABELS), supportedSplits=list(SPLIT_FILES),
                        normalization={"mean": [float(pixels.mean())], "std": [float(pixels.std())]},
                        preprocessing={"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"})
        _publish(upload_root() / summary["datasetId"], {"ownerId": owner_id, "metadata": metadata},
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

"""Validate uploaded ZIPs and manage custom datasets as 0–9 image folders."""
import base64
import hashlib
import io
import json
import os
from datetime import datetime, timezone
from pathlib import Path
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
MIN_TOTAL = 11
CANVAS = 28
LABELS = tuple(str(digit) for digit in range(10))
POOL = "pool"
POOL_FILE = "pool.npz"
LEGACY_FILES = {"train": "train.npz", "validation": "validation.npz"}
HOLDOUT_DEFAULT = "holdout_80_20"
CROSS_VALIDATION = "cross_validation_5"
HOLDOUT_FRACTIONS = {HOLDOUT_DEFAULT: 0.2, "holdout_70_30": 0.3}
VALIDATION_STRATEGIES = (*HOLDOUT_FRACTIONS, CROSS_VALIDATION)
# Fixed preprocessing avoids using holdout or fold statistics during training.
NORMALIZATION = {"mean": [0.1307], "std": [0.3081]}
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
    files = _zip_file_entries(archive)
    firsts = {parts[0] for parts, _ in files}
    depth = 0 if firsts <= set(LABELS) else 1
    if depth and (len(firsts) != 1 or firsts & {"train", "test", "validation"}):
        raise ValueError("目录结构应为 0–9，最多允许一层外部文件夹")
    for parts, entry in files:
        tail = parts[depth:]
        if len(tail) != 2 or tail[0] not in LABELS:
            raise ValueError(f"图片必须放在 0–9 对应的类别目录：{entry.filename}")
        suffix = Path(tail[-1]).suffix.lower()
        if suffix not in IMAGE_FORMATS:
            raise ValueError(f"仅支持 28×28 灰度 PNG 图片：{entry.filename}")
        yield int(tail[0]), entry, IMAGE_FORMATS[suffix]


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
    classes = [dict() for _ in LABELS]
    seen_at = {}
    duplicate_count = 0
    for label, entry, image_format in _image_entries(archive):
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
        previous = seen_at.setdefault(digest, label)
        if previous != label:
            raise ValueError(f"标签冲突：{entry.filename} 与类别 {previous} 中的图片内容相同")
        if digest in classes[label]:
            duplicate_count += 1
        else:
            classes[label][digest] = pixels
    return classes, duplicate_count


def _fingerprint(names):
    digest = hashlib.sha256()
    for label, name in sorted(names):
        digest.update(f"{label}/{name}\n".encode("utf-8"))
    return digest.hexdigest()[:16]


def _pool_metadata(counts, version):
    total = sum(counts)
    reasons = (["数据集为空"] if total == 0 else
               [f"至少需要 {MIN_TOTAL} 张图片（当前 {total} 张）"] if total < MIN_TOTAL else [])
    return {
        "datasetVersion": version, "splitMode": POOL, "sampleCount": total,
        "classCounts": counts, "trainCount": total, "validationCount": 0,
        "trainable": not reasons, "reasons": reasons, "supportedSplits": [POOL],
        "validationStrategies": list(VALIDATION_STRATEGIES), "defaultValidationStrategy": HOLDOUT_DEFAULT,
        "normalization": NORMALIZATION,
    }


def _arrays(split):
    images, labels = zip(*split)
    return np.stack([np.asarray(image) for image in images]), np.asarray(labels, dtype=np.int64)


def _write_arrays(root, split, images, labels):
    for image, label in zip(images, labels):
        folder = root / split / str(int(label))
        folder.mkdir(parents=True, exist_ok=True)
        (folder / _image_name(image)).write_bytes(_png_bytes(image))


def _publish(folder, manifest, arrays):
    if (read_manifest(folder) or {}).get("metadata") == manifest["metadata"] \
            and (folder / POOL_FILE).is_file() \
            and (folder / IMAGES_DIR).is_dir():
        return
    folder.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=folder.parent, prefix=".import-") as temporary:
        staging = Path(temporary) / "dataset"
        staging.mkdir()
        _write_arrays(staging / IMAGES_DIR, POOL, *arrays)
        _write_pack(staging / POOL_FILE, *arrays)
        (staging / "index.json").write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
        try:
            staging.rename(folder)
        except OSError:
            # Concurrent confirmation may already have published this same version.
            if (read_manifest(folder) or {}).get("metadata") != manifest["metadata"] \
                    or not (folder / POOL_FILE).is_file():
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
            classes, duplicates = _read_samples(archive)
    except (zipfile.BadZipFile, UnicodeError, OSError):
        raise ValueError("无法读取 ZIP，请重新压缩数据集") from None
    class_counts = [len(group) for group in classes]
    total = sum(class_counts)
    if total < MIN_TOTAL:
        raise ValueError(f"数据集至少需要 {MIN_TOTAL} 张不同的有效图片（当前 {total} 张）")
    samples = [(group[key], label) for label, group in enumerate(classes) for key in sorted(group)]
    previews = [{"label": label, "pngBase64": base64.b64encode(_png_bytes(group[min(group)])).decode("ascii")}
                for label, group in enumerate(classes) if group]
    version = _fingerprint((label, _image_name(image)) for image, label in samples)
    pool = _pool_metadata(class_counts, version)
    summary = {"datasetId": None, "name": name, "datasetVersion": version, "splitMode": POOL,
               "classCounts": class_counts, "sampleCount": total, "trainCount": total,
               "validationCount": 0, "duplicateCount": duplicates}
    if not validate_only:
        path_key = hashlib.sha256(json.dumps([owner_id, name, version]).encode("utf-8")).hexdigest()
        summary["datasetId"] = "custom_" + path_key[:32]
        metadata = {"datasetId": summary["datasetId"], "name": name, **pool,
                    "source": "upload", "taskType": "digit_classification", "inputShape": [1, 28, 28],
                    "numClasses": 10, "description": "网页导入的手写数字图片", "classNames": list(LABELS),
                    "preprocessing": {"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"}}
        with _lock:
            _publish(upload_root() / summary["datasetId"],
                     {"ownerId": owner_id, "metadata": metadata, "updatedAt": _now()}, _arrays(samples))
    return {**summary, "previews": previews}


def _loader(data, images, labels, *, train):
    images = torch.from_numpy(images).unsqueeze(1).float().div_(255)
    images.sub_(data["normalize_mean"]).div_(data["normalize_std"])
    return DataLoader(TensorDataset(images, torch.from_numpy(labels)),
                      batch_size=data["batch_size" if train else "test_batch_size"], shuffle=train)


def _load_arrays(path):
    with np.load(path, allow_pickle=False) as pack:
        return pack["images"], pack["labels"]


def _load_pool(data):
    root = Path(data["cache_dir"])
    with _lock:
        metadata = ensure_pool(root)["metadata"]
        if data.get("dataset_version") != metadata["datasetVersion"]:
            raise ValueError("样本池已变更，请重新提交训练任务")
        return _load_arrays(root / POOL_FILE)


def _pool_loader(data, images, labels, indices, *, train):
    return _loader(data, images[indices], labels[indices], train=train)


def build_uploaded_dataloaders(cfg):
    data = cfg["data"]
    root = Path(data["cache_dir"])
    strategy = data.get("validation_strategy")
    # Resume pre-pool jobs with their original files and preprocessing.
    with _lock:
        meta = ensure_pool(root)["metadata"]
        legacy_version = meta.get("legacyDatasetVersion")
        if strategy is None and legacy_version and data.get("dataset_version") == legacy_version:
            train, validation = (_load_arrays(root / name) for name in LEGACY_FILES.values())
            return _loader(data, *train, train=True), _loader(data, *validation, train=False)
    if strategy == CROSS_VALIDATION:
        raise ValueError("五折交叉验证须通过在线训练任务运行")
    images, labels = _load_pool(data)
    indices = np.random.default_rng(cfg["experiment"].get("seed", 42)).permutation(len(labels))
    validation_count = round(len(labels) * HOLDOUT_FRACTIONS[strategy or HOLDOUT_DEFAULT])
    return (_pool_loader(data, images, labels, indices[validation_count:], train=True),
            _pool_loader(data, images, labels, indices[:validation_count], train=False))


def cross_validation_loaders(cfg):
    data = cfg["data"]
    images, labels = _load_pool(data)
    indices = np.random.default_rng(cfg["experiment"].get("seed", 42)).permutation(len(labels))
    folds = np.array_split(indices, 5)
    loaders = [(_pool_loader(data, images, labels, np.concatenate(folds[:i] + folds[i + 1:]), train=True),
                _pool_loader(data, images, labels, fold, train=False)) for i, fold in enumerate(folds)]
    return loaders, _loader(data, images, labels, train=True)


def _check_split(split):
    if split not in ("train", "test", "validation", POOL):
        raise ValueError("样本池不区分训练集和测试集")


def _dataset_folder(dataset_id):
    if not isinstance(dataset_id, str) or not DATASET_ID.fullmatch(dataset_id):
        raise ValueError("数据集 ID 不合法")
    folder = upload_root() / dataset_id
    if read_manifest(folder) is None:
        raise DatasetNotFound("数据集不存在")
    return folder


def ensure_pool(folder):
    """Combine existing images or legacy packs once, preserving the original data."""
    with _lock:
        manifest = read_manifest(folder)
        if manifest is None:
            raise DatasetNotFound("数据集不存在")
        metadata = manifest["metadata"]
        if metadata.get("splitMode") == POOL:
            return manifest
        base = folder / IMAGES_DIR
        target = base / POOL
        if not target.is_dir():
            had_images = base.is_dir()
            base.mkdir(exist_ok=True)
            with tempfile.TemporaryDirectory(dir=folder, prefix=".pool-") as temporary:
                staging = Path(temporary)
                (staging / POOL).mkdir()
                for split, filename in LEGACY_FILES.items():
                    if had_images and any((base / legacy).is_dir() for legacy in LEGACY_FILES):
                        for label in LABELS:
                            for path in (base / split / label).glob("*.png"):
                                destination = staging / POOL / label / path.name
                                destination.parent.mkdir(exist_ok=True)
                                shutil.copy2(path, destination)
                    elif (folder / filename).is_file():
                        _write_arrays(staging, POOL, *_load_arrays(folder / filename))
                (staging / POOL).rename(target)
        if all((folder / filename).is_file() for filename in LEGACY_FILES.values()):
            metadata["legacyDatasetVersion"] = metadata.get("datasetVersion")
        return _rebuild_pool(folder, manifest)


def _pool_paths(folder):
    base = folder / IMAGES_DIR / POOL
    return {label: sorted((base / str(label)).glob("*.png")) for label in range(10)}


def _write_pack(path, images, labels):
    temporary = path.with_name(path.name + ".tmp")
    with temporary.open("wb") as handle:
        np.savez_compressed(handle, images=images, labels=labels)
    os.replace(temporary, path)


def _write_index(folder, manifest):
    temporary = folder / "index.json.tmp"
    temporary.write_text(json.dumps(manifest, ensure_ascii=False), encoding="utf-8")
    os.replace(temporary, folder / "index.json")


def _rebuild_pool(folder, manifest):
    paths = _pool_paths(folder)
    counts = [len(files) for files in paths.values()]
    version = _fingerprint((label, path.name) for label, files in paths.items() for path in files)
    metadata = manifest["metadata"]
    metadata.update(_pool_metadata(counts, version))
    if metadata["trainable"]:
        samples = []
        for label, files in paths.items():
            for path in files:
                with Image.open(path) as image:
                    samples.append((dataset_pixels(image), label))
        _write_pack(folder / POOL_FILE, *_arrays(samples))
    else:
        (folder / POOL_FILE).unlink(missing_ok=True)
    manifest["updatedAt"] = _now()
    _write_index(folder, manifest)
    return manifest


def _summary(folder, manifest):
    metadata = manifest["metadata"]
    return {
        "datasetId": folder.name, "name": metadata.get("name") or folder.name, "ownerId": manifest["ownerId"],
        "datasetVersion": metadata["datasetVersion"], "splitMode": POOL, "classCounts": metadata["classCounts"],
        "trainCount": metadata["sampleCount"], "validationCount": 0, "trainClassCounts": metadata["classCounts"],
        "validationClassCounts": [0] * 10, "imageCount": metadata["sampleCount"], "sampleCount": metadata["sampleCount"],
        "trainable": metadata["trainable"], "reasons": metadata["reasons"], "updatedAt": manifest.get("updatedAt"),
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
            summaries.append(_summary(folder, ensure_pool(folder)))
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
            "datasetId": dataset_id, "name": name, **_pool_metadata([0] * 10, "empty"),
            "source": "upload", "taskType": "digit_classification", "inputShape": [1, 28, 28],
            "numClasses": 10, "classNames": list(LABELS),
            "description": "管理员创建的自定义手写数字数据集",
            "preprocessing": {"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"},
        }
        staging = root / (".create-" + dataset_id)
        shutil.rmtree(staging, ignore_errors=True)
        (staging / IMAGES_DIR / POOL).mkdir(parents=True)
        manifest = {"ownerId": owner_id, "metadata": metadata, "updatedAt": _now()}
        _write_index(staging, manifest)
        folder = root / dataset_id
        staging.rename(folder)
        return _summary(folder, manifest)


def image_page(dataset_id, split, page, size, label="all"):
    with _lock:
        folder = _dataset_folder(dataset_id)
        _check_split(split)
        ensure_pool(folder)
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
        paths = _pool_paths(folder)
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
            "split": "train",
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
        _check_split(split)
        manifest = ensure_pool(folder)
        if type(label) is not int or not 0 <= label <= 9:
            raise ValueError("label 必须是 0–9 的整数")
        if not uploads:
            raise ValueError("请至少选择一张图片")
        if len(uploads) > MAX_BATCH:
            raise ValueError(f"一次最多添加 {MAX_BATCH} 张图片")
        owners = {path.name: digit for digit, files in _pool_paths(folder).items() for path in files}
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
            target = folder / IMAGES_DIR / POOL / str(label)
            target.mkdir(parents=True, exist_ok=True)
            (target / name).write_bytes(_png_bytes(pixels))
        if prepared:
            manifest["metadata"].pop("legacyDatasetVersion", None)
            _rebuild_pool(folder, manifest)
        metadata = manifest["metadata"]
        return {"added": len(prepared), "duplicates": duplicates,
                "sampleCount": metadata["sampleCount"], "trainCount": metadata["sampleCount"], "validationCount": 0,
                "trainable": metadata.get("trainable", False), "reasons": metadata.get("reasons") or []}


def delete_images(dataset_id, split, names):
    with _lock:
        folder = _dataset_folder(dataset_id)
        _check_split(split)
        manifest = ensure_pool(folder)
        if not isinstance(names, (list, tuple)) or not names:
            raise ValueError("请选择要删除的图片")
        if len(names) > MAX_BATCH:
            raise ValueError(f"一次最多删除 {MAX_BATCH} 张图片")
        known = {path.name: (digit, path)
                 for digit, files in _pool_paths(folder).items() for path in files}
        targets = {}
        for name in names:
            if not isinstance(name, str) or not IMAGE_NAME.fullmatch(name):
                raise ValueError(f"图片名称不合法：{name}")
            if name not in known:
                raise ValueError(f"图片不存在：{name}")
            targets[name] = known[name]
        for _, path in targets.values():
            path.unlink()
        manifest["metadata"].pop("legacyDatasetVersion", None)
        _rebuild_pool(folder, manifest)
        metadata = manifest["metadata"]
        return {"deleted": len(targets),
                "sampleCount": metadata["sampleCount"], "trainCount": metadata["sampleCount"], "validationCount": 0,
                "trainable": metadata.get("trainable", False), "reasons": metadata.get("reasons") or []}

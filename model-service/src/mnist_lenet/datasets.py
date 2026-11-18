"""Dataset metadata and loader registration. Queries inspect local files only."""
import copy
from pathlib import Path

from .config import load_config
from .data import TRAIN_FILE, TEST_FILE, _build_mnist_dataloaders
from .emnist import MEAN, STD, SPLIT_FILES, build_emnist_dataloaders

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_CONFIG = ROOT / "configs/default.yaml"
DATASETS = {}


def register_dataset(metadata: dict, loader, default_data: dict, split_files: dict):
    """Register a real loader and its local split files (paths relative to cache_dir)."""
    identifier = metadata["datasetId"]
    if identifier in DATASETS:
        raise ValueError(f"数据集已注册: {identifier}")
    DATASETS[identifier] = {"metadata": copy.deepcopy(metadata), "loader": loader,
                            "default_data": copy.deepcopy(default_data), "split_files": dict(split_files)}


def dataset_info(dataset_id: str, cache_dir=None):
    if dataset_id not in DATASETS:
        raise ValueError(f"未注册的数据集: {dataset_id}")
    entry = DATASETS[dataset_id]
    info = copy.deepcopy(entry["metadata"])
    cache = Path(cache_dir) if cache_dir is not None else Path(entry["default_data"]["cache_dir"])
    if cache_dir is None and not cache.is_absolute():
        cache = ROOT / cache
    info["availability"] = "available" if all((cache / path).is_file()
        for path in entry["split_files"].values()) else "unavailable"
    return info


def dataset_catalog():
    return [dataset_info(identifier) for identifier in DATASETS]


_data = load_config(DEFAULT_CONFIG)["data"]
register_dataset(
    {"datasetId": "mnist", "name": "MNIST", "description": "本地 MNIST Parquet 手写数字数据集",
     "taskType": "digit_classification", "inputShape": [1, 28, 28], "numClasses": 10,
     "classNames": [str(i) for i in range(10)], "datasetVersion": None,
     "normalization": {"mean": [_data["normalize_mean"]], "std": [_data["normalize_std"]]},
     "preprocessing": {"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"},
     "supportedSplits": ["train", "test"]},
    _build_mnist_dataloaders, _data, {"train": TRAIN_FILE, "test": TEST_FILE})

register_dataset(
    {"datasetId": "emnist_mnist", "name": "EMNIST MNIST", "description": "NIST EMNIST 的 MNIST 子集，本地 IDX 文件",
     "taskType": "digit_classification", "inputShape": [1, 28, 28], "numClasses": 10,
     "classNames": [str(i) for i in range(10)], "datasetVersion": None,
     "normalization": {"mean": [MEAN], "std": [STD]},
     "preprocessing": {"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"},
     "supportedSplits": ["train", "test"]},
    build_emnist_dataloaders,
    {**_data, "cache_dir": "./data/emnist_mnist", "normalize_mean": MEAN, "normalize_std": STD, "allow_download": False},
    SPLIT_FILES)

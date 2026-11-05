from __future__ import annotations

import io
from pathlib import Path

import pyarrow.parquet as pq
from PIL import Image
from torch.utils.data import DataLoader, Dataset
from torchvision import transforms

TRAIN_FILE = "train-00000-of-00001.parquet"
TEST_FILE = "test-00000-of-00001.parquet"


def ensure_mnist_parquet(cache_dir: str | Path) -> tuple[Path, Path]:
    """确保本地有 MNIST parquet，没有则从 HuggingFace 下载。"""
    cache_dir = Path(cache_dir)
    cache_dir.mkdir(parents=True, exist_ok=True)
    train_path = cache_dir / TRAIN_FILE
    test_path = cache_dir / TEST_FILE

    if train_path.exists() and test_path.exists():
        return train_path, test_path

    from huggingface_hub import snapshot_download
    print(f"[data] downloading MNIST -> {cache_dir.resolve()}")
    snapshot_download(
        repo_id="ylecun/mnist",
        repo_type="dataset",
        local_dir=str(cache_dir),
        allow_patterns=["*.parquet"],
    )
    if not (train_path.exists() and test_path.exists()):
        raise FileNotFoundError(f"parquet not found under {cache_dir} after download")
    return train_path, test_path


class ParquetMNIST(Dataset):
    """从 parquet 读 MNIST，image 字段是 {'bytes': PNG, 'path': None}。"""

    def __init__(self, path: str | Path, transform=None):
        table = pq.read_table(str(path)).to_pydict()
        self.images = table["image"]
        self.labels = table["label"]
        self.transform = transform

    def __len__(self) -> int:
        return len(self.labels)

    def __getitem__(self, idx):
        img = Image.open(io.BytesIO(self.images[idx]["bytes"]))
        label = int(self.labels[idx])
        if self.transform is not None:
            img = self.transform(img)
        return img, label


def build_transform(mean: float, std: float):
    return transforms.Compose([
        transforms.ToTensor(),
        transforms.Normalize((mean,), (std,)),
    ])


def _build_mnist_dataloaders(cfg: dict):
    dcfg = cfg["data"]
    if dcfg.get("allow_download", True):
        train_path, test_path = ensure_mnist_parquet(dcfg["cache_dir"])
    else:
        train_path, test_path = (Path(dcfg["cache_dir"]) / name for name in (TRAIN_FILE, TEST_FILE))
        if not train_path.is_file() or not test_path.is_file():
            raise FileNotFoundError("本地 MNIST 划分文件不完整，在线训练不自动下载")

    tf = build_transform(dcfg["normalize_mean"], dcfg["normalize_std"])
    train_ds = ParquetMNIST(train_path, transform=tf)
    test_ds  = ParquetMNIST(test_path,  transform=tf)

    nw = dcfg.get("num_workers", 0)
    train_loader = DataLoader(
        train_ds, batch_size=dcfg["batch_size"], shuffle=True,
        num_workers=nw, pin_memory=(nw > 0),
    )
    test_loader = DataLoader(
        test_ds, batch_size=dcfg.get("test_batch_size", 256), shuffle=False,
        num_workers=nw, pin_memory=(nw > 0),
    )
    return train_loader, test_loader


def build_dataloaders(cfg: dict):
    from .datasets import DATASETS
    dataset_id = cfg["data"].get("dataset_id", "mnist")
    if dataset_id not in DATASETS:
        raise ValueError(f"未注册的数据集: {dataset_id}")
    return DATASETS[dataset_id]["loader"](cfg)

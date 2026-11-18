"""Read the local NIST EMNIST MNIST split in gzip-compressed IDX format."""
import gzip
import struct
from pathlib import Path

import numpy as np
from PIL import Image
from torch.utils.data import DataLoader, Dataset

from .data import build_transform

SPLIT_FILES = {
    f'{split}_{kind}': f'emnist-mnist-{split}-{suffix}.gz'
    for split in ('train', 'test')
    for kind, suffix in (('images', 'images-idx3-ubyte'), ('labels', 'labels-idx1-ubyte'))
}
MEAN = 0.1733044530312125
STD = 0.33172007440425666


def read_idx(path, header, shape):
    with gzip.open(path, 'rb') as source:
        expected = struct.pack(f'>{len(header)}I', *header)
        if source.read(len(expected)) != expected:
            raise ValueError(f'EMNIST IDX 文件头不合法：{path.name}')
        size = int(np.prod(shape))
        data = source.read(size + 1)
        if len(data) != size:
            raise ValueError(f'EMNIST IDX 数据长度不匹配：{path.name}')
    return np.frombuffer(data, dtype=np.uint8).reshape(shape)


class EmnistMnist(Dataset):
    def __init__(self, directory, split, transform):
        count = {'train': 60_000, 'test': 10_000}[split]
        self.images = read_idx(directory / SPLIT_FILES[f'{split}_images'], (2051, count, 28, 28), (count, 28, 28))
        self.labels = read_idx(directory / SPLIT_FILES[f'{split}_labels'], (2049, count), (count,))
        if np.any(self.labels > 9):
            raise ValueError('EMNIST MNIST 标签必须在 0–9 范围内')
        self.transform = transform

    def __len__(self):
        return len(self.labels)

    def __getitem__(self, index):
        # NIST IDX pixels use the opposite row/column order from PIL images.
        image = Image.fromarray(self.images[index].T)
        return self.transform(image), int(self.labels[index])


def build_emnist_dataloaders(cfg):
    data = cfg['data']
    directory = Path(data['cache_dir'])
    transform = build_transform(data['normalize_mean'], data['normalize_std'])
    workers = data.get('num_workers', 0)
    train = DataLoader(EmnistMnist(directory, 'train', transform), batch_size=data['batch_size'],
                       shuffle=True, num_workers=workers)
    test = DataLoader(EmnistMnist(directory, 'test', transform), batch_size=data.get('test_batch_size', 256),
                      shuffle=False, num_workers=workers)
    return train, test

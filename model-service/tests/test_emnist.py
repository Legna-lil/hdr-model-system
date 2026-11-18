import gzip
import struct
import tempfile
import unittest
from pathlib import Path

from mnist_lenet.data import build_dataloaders
from mnist_lenet.datasets import ROOT, dataset_info
from mnist_lenet.emnist import read_idx
from mnist_lenet.training_config import training_options, to_yaml_config


class EmnistTests(unittest.TestCase):
    def test_invalid_idx_header_and_length_are_rejected(self):
        with tempfile.TemporaryDirectory(dir=ROOT / '.runtime/tmp') as directory:
            path = Path(directory) / 'fixture.gz'
            for contents in (struct.pack('>2I', 2051, 1), struct.pack('>2I', 2049, 1) + b'\x00\x01'):
                path.write_bytes(gzip.compress(contents))
                with self.assertRaises(ValueError):
                    read_idx(path, (2049, 1), (1,))

    def test_local_emnist_batches_and_training_options(self):
        if dataset_info('emnist_mnist')['availability'] != 'available':
            self.skipTest('本地 EMNIST MNIST 文件未准备')
        options = training_options()
        self.assertTrue(any(row['datasetId'] == 'emnist_mnist' and row['modelType'] == 'lenet'
                            and row['compatible'] for row in options['compatibility']))
        cfg = to_yaml_config({**options['defaults'], 'datasetId': 'emnist_mnist'})
        cfg['data']['cache_dir'] = str(ROOT / 'data/emnist_mnist')
        train, test = build_dataloaders(cfg)
        self.assertEqual((len(train.dataset), len(test.dataset)), (60_000, 10_000))
        images, labels = next(iter(test))
        self.assertEqual(tuple(images.shape[1:]), (1, 28, 28))
        self.assertTrue(((labels >= 0) & (labels <= 9)).all().item())

"""训练入口

python scripts/train.py
python scripts/train.py --set training.lr=0.0005 training.epochs=20
python scripts/train.py --resume runs/lenet_mnist/checkpoints/last.pth
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from mnist_lenet.config import deep_merge, load_config, parse_override
from mnist_lenet.data import build_dataloaders
from mnist_lenet.models import build_model
from mnist_lenet.trainer import Trainer
from mnist_lenet.utils import set_seed
from mnist_lenet.training_config import validate_training_config


def parse_args(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--config", default="configs/default.yaml")
    ap.add_argument("--set", nargs="*", default=[], metavar="KEY=VALUE",
                    help="覆盖配置项，如 training.lr=0.0005")
    ap.add_argument("--resume", default=None,
                    help="从 checkpoint 恢复训练（通常是 .../checkpoints/last.pth）")
    return ap.parse_args(argv)


def main():
    args = parse_args()

    overrides: dict = {}
    for s in args.set:
        overrides = deep_merge(overrides, parse_override(s))

    cfg = load_config(args.config, overrides)
    validate_training_config(cfg)
    set_seed(cfg["experiment"].get("seed", 42))

    train_loader, test_loader = build_dataloaders(cfg)
    model = build_model(
        cfg["model"]["name"],
        num_classes=cfg["model"]["num_classes"],
        dropout=cfg["model"].get("dropout", 0.3),
    )

    trainer = Trainer(cfg)
    trainer.fit(model, train_loader, test_loader, resume_from=args.resume)


if __name__ == "__main__":
    main()

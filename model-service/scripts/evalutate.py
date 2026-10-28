"""在测试集上评估指定 checkpoint

python scripts/evaluate.py --checkpoint runs/lenet_mnist/best_model.pth
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import torch

from mnist_lenet import metrics, visualize
from mnist_lenet.config import load_config
from mnist_lenet.data import build_dataloaders
from mnist_lenet.models import build_model
from mnist_lenet.trainer import evaluate_model
from mnist_lenet.utils import resolve_device


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--config", default="configs/default.yaml")
    ap.add_argument("--checkpoint", required=True,
                    help=".pth 文件（state_dict 或完整 checkpoint 均可）")
    args = ap.parse_args()

    cfg = load_config(args.config)
    device = resolve_device(cfg.get("device", "auto"))

    _, test_loader = build_dataloaders(cfg)
    model = build_model(
        cfg["model"]["name"],
        num_classes=cfg["model"]["num_classes"],
        dropout=cfg["model"].get("dropout", 0.3),
    ).to(device)

    state = torch.load(args.checkpoint, map_location=device)
    model.load_state_dict(state["model"] if "model" in state else state)
    model.eval()

    loss, acc, preds, labels = evaluate_model(
        model, test_loader, torch.nn.CrossEntropyLoss(), device, return_preds=True)
    print(f"test_loss = {loss:.4f}, test_acc = {acc:.2f}%")

    cm = metrics.confusion_matrix(labels.numpy(), preds.numpy())
    correct, total = metrics.per_class_accuracy(cm)
    print("\nper-class accuracy:")
    for i in range(10):
        print(f"  {i}: {100*correct[i]/total[i]:6.2f}%  ({correct[i]:4d}/{total[i]:4d})")

    out_dir = Path(cfg["experiment"]["output_dir"]) / cfg["experiment"]["name"] / "figures"
    out_dir.mkdir(parents=True, exist_ok=True)
    visualize.save_confusion_matrix(cm, out_dir / "confusion_matrix.png")

    images, labs = next(iter(test_loader))
    with torch.no_grad():
        p = model(images.to(device)).argmax(1).cpu()
    visualize.save_sample_predictions(
        images, labs, p, out_dir / "sample_predictions.png",
        mean=cfg["data"]["normalize_mean"], std=cfg["data"]["normalize_std"])

    print(f"\nfigures saved to {out_dir}")


if __name__ == "__main__":
    main()
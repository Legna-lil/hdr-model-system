"""单图推理（用于对接 Flask 服务前的本地测试）

python scripts/predict.py --checkpoint runs/lenet_mnist/best_model.pth --image digit.png
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

import numpy as np
import torch
from PIL import Image
from torchvision import transforms

from mnist_lenet.config import load_config
from mnist_lenet.models import build_model
from mnist_lenet.utils import resolve_device


def preprocess(path: str, mean: float, std: float) -> torch.Tensor:
    img = Image.open(path)
    if img.mode != "L":
        img = img.convert("L")

    arr = np.asarray(img, dtype=np.float32) / 255.0
    ys, xs = np.where(arr > 0.1)
    if len(ys) == 0:
        raise ValueError("empty image (no white pixels)")
    crop = arr[ys.min():ys.max() + 1, xs.min():xs.max() + 1]

    try:
        BILINEAR = Image.Resampling.BILINEAR
    except AttributeError:
        BILINEAR = Image.BILINEAR
    crop_img = Image.fromarray((crop * 255).astype(np.uint8)).resize((20, 20), BILINEAR)

    mnist = np.zeros((28, 28), dtype=np.uint8)
    mnist[4:24, 4:24] = np.array(crop_img)

    tf = transforms.Compose([
        transforms.ToTensor(),
        transforms.Normalize((mean,), (std,)),
    ])
    return tf(Image.fromarray(mnist, mode="L")).unsqueeze(0)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--config", default="configs/default.yaml")
    ap.add_argument("--checkpoint", required=True)
    ap.add_argument("--image", required=True)
    args = ap.parse_args()

    cfg = load_config(args.config)
    device = resolve_device(cfg.get("device", "auto"))

    model = build_model(
        cfg["model"]["name"],
        num_classes=cfg["model"]["num_classes"],
        dropout=cfg["model"].get("dropout", 0.3),
    ).to(device)
    state = torch.load(args.checkpoint, map_location=device)
    model.load_state_dict(state["model"] if "model" in state else state)
    model.eval()

    x = preprocess(args.image,
                   cfg["data"]["normalize_mean"],
                   cfg["data"]["normalize_std"]).to(device)
    with torch.no_grad():
        probs = torch.softmax(model(x), dim=1)[0].cpu().numpy()
    pred = int(np.argmax(probs))
    print(f"prediction: {pred}   confidence: {probs[pred]*100:.2f}%")
    for i, p in enumerate(probs):
        bar = "█" * int(p * 30)
        print(f"  {i}: {bar:30s} {p*100:5.1f}%")


if __name__ == "__main__":
    main()
"""Evaluate existing weights without training or writing to the experiment directory."""
import io
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "src"))
import numpy as np
import pyarrow.parquet as pq
import torch
from PIL import Image, ImageOps
from torch.utils.data import DataLoader
from mnist_lenet.config import load_config
from mnist_lenet.data import ParquetMNIST, build_transform
from mnist_lenet.models import build_model


def main():
    torch.set_num_threads(2)
    cfg = load_config(ROOT / "runs/lenet_mnist/config.yaml")
    model = build_model(cfg["model"]["name"], num_classes=10,
                        dropout=cfg["model"].get("dropout", 0.3))
    state = torch.load(ROOT / "runs/lenet_mnist/best_model.pth", map_location="cpu", weights_only=True)
    model.load_state_dict(state["model"] if "model" in state else state)
    model.eval()
    test_path = ROOT / "data/mnist/test-00000-of-00001.parquet"
    dataset = ParquetMNIST(test_path, build_transform(cfg["data"]["normalize_mean"], cfg["data"]["normalize_std"]))
    correct = total = 0
    sample = None
    with torch.inference_mode():
        for images, labels in DataLoader(dataset, batch_size=256, shuffle=False):
            probs = torch.softmax(model(images), dim=1)
            assert probs.shape[1] == 10 and torch.isfinite(probs).all()
            assert torch.allclose(probs.sum(1), torch.ones(len(labels)), atol=1e-5)
            correct += (probs.argmax(1) == labels).sum().item()
            total += len(labels)
            if sample is None:
                sample = {"label": labels[0].item(), "prediction": probs[0].argmax().item(), "probabilities": probs[0].tolist()}
    result = {"total": total, "correct": correct, "accuracyPercent": 100 * correct / total, "device": "cpu", "singleSample": sample}
    out = ROOT / ".runtime"
    out.mkdir(exist_ok=True)
    (out / "evaluation.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
    table = pq.read_table(test_path).to_pydict()
    for digit in range(10):
        index = table["label"].index(digit)
        image = Image.open(io.BytesIO(table["image"][index]["bytes"])).convert("L")
        image.save(out / f"mnist-{digit}.png")
        ImageOps.invert(image).resize((320, 320)).save(out / f"digit-{digit}.png")
    print(json.dumps(result))


if __name__ == "__main__":
    main()

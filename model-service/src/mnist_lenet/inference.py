"""Shared LeNet loading and preprocessing for CLI and HTTP inference."""
from pathlib import Path

import numpy as np
import torch
from PIL import Image
from torchvision import transforms

from .config import load_config
from .models import build_model


def centered_digit(image: Image.Image) -> Image.Image:
    if image.width > 4096 or image.height > 4096:
        raise ValueError("图片宽高不能超过 4096 像素")
    if image.mode in ("RGBA", "LA") or "transparency" in image.info:
        rgba = image.convert("RGBA")
        background = Image.new("RGBA", rgba.size, "white")
        image = Image.alpha_composite(background, rgba)
    pixels = np.asarray(image.convert("L"), dtype=np.float32)
    if float(pixels.max() - pixels.min()) < 16:
        raise ValueError("图片为空白，请书写一个数字")
    border = np.concatenate((pixels[0], pixels[-1], pixels[:, 0], pixels[:, -1]))
    pixels = (255.0 - pixels if float(np.median(border)) > 127 else pixels) / 255.0
    ys, xs = np.where(pixels > 0.1)
    if len(ys) == 0:
        raise ValueError("图片为空白，请书写一个数字")
    crop = pixels[ys.min():ys.max() + 1, xs.min():xs.max() + 1]
    height, width = crop.shape
    scale = 20 / max(width, height)
    size = (max(1, round(width * scale)), max(1, round(height * scale)))
    digit = Image.fromarray((crop * 255).astype(np.uint8)).resize(size, Image.Resampling.BILINEAR)
    centered = Image.new("L", (28, 28), 0)
    centered.paste(digit, ((28 - size[0]) // 2, (28 - size[1]) // 2))
    return centered


def preprocess_image(image: Image.Image, mean: float, std: float) -> torch.Tensor:
    transform = transforms.Compose([transforms.ToTensor(), transforms.Normalize((mean,), (std,))])
    return transform(centered_digit(image)).unsqueeze(0)


class Predictor:
    def __init__(self, config_path: str | Path, checkpoint_path: str | Path):
        self.checkpoint_path = Path(checkpoint_path).resolve()
        cfg = load_config(config_path)
        self.mean = cfg["data"]["normalize_mean"]
        self.std = cfg["data"]["normalize_std"]
        self.model = build_model(cfg["model"]["name"], num_classes=cfg["model"]["num_classes"],
                                 dropout=cfg["model"].get("dropout", 0.3))
        state = torch.load(checkpoint_path, map_location="cpu", weights_only=True)
        self.model.load_state_dict(state["model"] if "model" in state else state)
        self.model.eval()

    def predict(self, image: Image.Image) -> dict:
        tensor = preprocess_image(image, self.mean, self.std)
        with torch.inference_mode():
            probabilities = torch.softmax(self.model(tensor), dim=1)[0].tolist()
        prediction = int(np.argmax(probabilities))
        return {"prediction": prediction, "confidence": probabilities[prediction],
                "probabilities": probabilities, "modelId": "lenet-mnist-001"}

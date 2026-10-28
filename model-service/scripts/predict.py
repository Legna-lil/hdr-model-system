"""Single-image CLI using the same preprocessing and model loader as the HTTP API."""
import argparse
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
from PIL import Image
from mnist_lenet.inference import Predictor, preprocess_image


def preprocess(path: str, mean: float, std: float):
    with Image.open(path) as image:
        return preprocess_image(image, mean, std)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--config", default="runs/lenet_mnist/config.yaml")
    parser.add_argument("--checkpoint", required=True)
    parser.add_argument("--image", required=True)
    args = parser.parse_args()
    predictor = Predictor(args.config, args.checkpoint)
    with Image.open(args.image) as image:
        result = predictor.predict(image)
    print(f"prediction: {result['prediction']}   confidence: {result['confidence'] * 100:.2f}%")
    for digit, probability in enumerate(result["probabilities"]):
        print(f"  {digit}: {probability * 100:5.2f}%")


if __name__ == "__main__":
    main()

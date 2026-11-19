import io
import sys
import unittest
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw
import torch
from mnist_lenet.inference import Predictor, preprocess_image

ROOT = Path(__file__).resolve().parents[1]

class PreprocessingTests(unittest.TestCase):
    def image(self, inverted=False):
        image = Image.new("L", (320, 320), 0 if inverted else 255)
        ImageDraw.Draw(image).rectangle((140, 60, 170, 260), fill=255 if inverted else 0)
        return image

    def test_white_canvas_preserves_tall_digit_and_centers_it(self):
        tensor = preprocess_image(self.image(), 0, 1)
        self.assertEqual(tuple(tensor.shape), (1, 1, 28, 28))
        pixels = tensor[0, 0].numpy()
        ys, xs = np.where(pixels > 0.1)
        self.assertEqual(int(ys.max() - ys.min() + 1), 20)
        self.assertLessEqual(int(xs.max() - xs.min() + 1), 4)
        self.assertAlmostEqual(float(xs.mean()), 13.5, delta=1)
        self.assertAlmostEqual(float(ys.mean()), 13.5, delta=1)

    def test_black_background_and_white_canvas_have_equivalent_tensors(self):
        self.assertTrue(torch.allclose(preprocess_image(self.image(), 0, 1), preprocess_image(self.image(True), 0, 1)))

    def test_blank_white_and_black_images_are_rejected(self):
        for color in (0, 255):
            with self.assertRaises(ValueError):
                preprocess_image(Image.new("L", (320, 320), color), 0, 1)

    def test_transparent_input_composites_on_white(self):
        image = Image.new("RGBA", (320, 320), (0, 0, 0, 0))
        ImageDraw.Draw(image).rectangle((140, 60, 170, 260), fill=(0, 0, 0, 255))
        self.assertTrue(torch.allclose(preprocess_image(self.image(), 0, 1), preprocess_image(image, 0, 1)))

class RealModelTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.predictor = Predictor(ROOT / "runs/lenet_mnist/config.yaml", ROOT / "runs/lenet_mnist/best_model.pth")

    def test_existing_mnist_examples_return_valid_probabilities(self):
        import pyarrow.parquet as pq
        from PIL import ImageOps
        table = pq.read_table(ROOT / "data/mnist/test-00000-of-00001.parquet").to_pydict()
        for digit in (0, 1, 7):
            index = table["label"].index(digit)
            image = Image.open(io.BytesIO(table["image"][index]["bytes"])).convert("L")
            result = self.predictor.predict(ImageOps.invert(image).resize((320, 320)))
            self.assertEqual(result["prediction"], digit)
            self.assertEqual(len(result["probabilities"]), 10)
            self.assertAlmostEqual(sum(result["probabilities"]), 1, places=5)
            self.assertTrue(all(0 <= p <= 1 for p in result["probabilities"]))
            self.assertEqual(result["confidence"], max(result["probabilities"]))


class SmallCnnTests(unittest.TestCase):
    def test_training_output_and_saved_weights_work_in_predictor(self):
        import tempfile
        import yaml
        from mnist_lenet.models import build_model
        from mnist_lenet.training_config import training_options, to_yaml_config

        cfg = to_yaml_config({**training_options()['defaults'], 'modelType': 'small_cnn'})
        model = build_model(cfg['model']['name'], num_classes=10, dropout=cfg['model']['dropout'])
        logits = model(torch.ones(2, 1, 28, 28))
        self.assertEqual(tuple(logits.shape), (2, 10))
        loss = torch.nn.functional.cross_entropy(logits, torch.tensor([0, 9]))
        self.assertTrue(torch.isfinite(loss).item())
        loss.backward()

        image = Image.new('L', (28, 28), 255)
        ImageDraw.Draw(image).line((14, 5, 14, 23), fill=0, width=2)
        tensor = preprocess_image(image, cfg['data']['normalize_mean'], cfg['data']['normalize_std'])
        model.eval()
        with torch.inference_mode():
            expected = model(tensor).softmax(dim=1)[0]
        with tempfile.TemporaryDirectory(dir=ROOT / '.runtime/tmp') as directory:
            config = Path(directory) / 'config.yaml'
            weights = Path(directory) / 'best_model.pth'
            config.write_text(yaml.safe_dump(cfg), encoding='utf-8')
            torch.save(model.state_dict(), weights)
            result = Predictor(config, weights).predict(image)

        torch.testing.assert_close(torch.tensor(result['probabilities']), expected)
        self.assertEqual(result['prediction'], int(expected.argmax()))

if __name__ == "__main__":
    unittest.main()

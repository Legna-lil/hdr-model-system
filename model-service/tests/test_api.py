import io
import unittest
from unittest.mock import patch
from PIL import Image, ImageDraw
from fastapi.testclient import TestClient
from api.main import app


def png(blank=False):
    image = Image.new("RGB", (320, 320), "white")
    if not blank:
        ImageDraw.Draw(image).line((160, 60, 160, 260), fill="black", width=18)
    buf = io.BytesIO()
    image.save(buf, "PNG")
    return buf.getvalue()


class ApiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.context = TestClient(app)
        cls.client = cls.context.__enter__()

    @classmethod
    def tearDownClass(cls):
        cls.context.__exit__(None, None, None)

    def test_health_reports_loaded_model(self):
        response = self.client.get("/health")
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["modelId"], "lenet-mnist-001")
        self.assertTrue(response.json()["modelLoaded"])

    def test_real_prediction_returns_ten_probabilities(self):
        response = self.client.post("/predict", files={"file": ("one.png", png(), "image/png")})
        self.assertEqual(response.status_code, 200, response.text)
        result = response.json()
        self.assertEqual(len(result["probabilities"]), 10)
        self.assertIn(result["prediction"], range(10))
        self.assertAlmostEqual(sum(result["probabilities"]), 1, places=5)
        self.assertEqual(result["confidence"], max(result["probabilities"]))

    def test_explicit_model_selection_and_unknown_model(self):
        from api.main import experiments
        from api.experiments import DELETED_MODEL_MARKER
        candidates = []
        for info in experiments.catalog().values():
            if info.get('kind') != 'online':
                continue
            model_id = info['modelId']
            if (info['directory'] / DELETED_MODEL_MARKER).exists():
                self.assertEqual(self.client.get('/models/' + model_id + '/ready').status_code, 404)
            else:
                candidates.append(model_id)
        for model_id in ['lenet-mnist-001'] + candidates:
            ready = self.client.get('/models/' + model_id + '/ready')
            self.assertEqual(ready.status_code, 200, ready.text)
            response = self.client.post('/predict', data={'modelId': model_id}, files={'file': ('digit.png', png(), 'image/png')})
            self.assertEqual(response.status_code, 200, response.text)
            self.assertEqual(response.json()['modelId'], model_id)
        self.assertEqual(self.client.get('/models/missing/ready').status_code, 404)
        self.assertEqual(self.client.post('/predict', data={'modelId': 'missing'}, files={'file': ('digit.png', png(), 'image/png')}).status_code, 404)
        if candidates:
            with patch('api.main.Predictor', side_effect=RuntimeError('broken fixture')):
                self.assertEqual(self.client.get('/models/' + candidates[0] + '/ready').status_code, 503)
            self.assertEqual(self.client.post('/predict', files={'file': ('digit.png', png(), 'image/png')}).json()['modelId'], 'lenet-mnist-001')

    def test_blank_invalid_missing_and_oversized_images_fail(self):
        for data, mime, status in [(png(True), "image/png", 400), (b"not-an-image", "image/png", 400),
                                    (png(), "text/plain", 400), (b"x" * (2 * 1024 * 1024 + 1), "image/png", 413)]:
            response = self.client.post("/predict", files={"file": ("digit.png", data, mime)})
            self.assertEqual(response.status_code, status, response.text)
        self.assertEqual(self.client.post("/predict").status_code, 422)

    def test_real_mnist_canvas_examples_have_expected_classes(self):
        from pathlib import Path
        from PIL import ImageOps
        import pyarrow.parquet as pq
        root = Path(__file__).resolve().parents[1]
        samples = pq.read_table(root / "data/mnist/test-00000-of-00001.parquet").to_pydict()
        for digit in (0, 1, 7):
            index = samples["label"].index(digit)
            with Image.open(io.BytesIO(samples["image"][index]["bytes"])) as image:
                canvas = ImageOps.invert(image.convert("L")).resize((320, 320))
                buffer = io.BytesIO()
                canvas.save(buffer, "PNG")
            response = self.client.post("/predict", files={"file": ("digit.png", buffer.getvalue(), "image/png")})
            self.assertEqual(response.status_code, 200, response.text)
            self.assertEqual(response.json()["prediction"], digit)

    def test_oversized_decoded_dimensions_fail(self):
        buf = io.BytesIO()
        Image.new("L", (4097, 1), 255).save(buf, "PNG")
        response = self.client.post("/predict", files={"file": ("wide.png", buf.getvalue(), "image/png")})
        self.assertEqual(response.status_code, 400)

class StartupTests(unittest.TestCase):
    def test_missing_weights_fail_startup_instead_of_reporting_healthy(self):
        with patch("api.main.Predictor", side_effect=FileNotFoundError("missing weights")):
            with self.assertRaises(FileNotFoundError):
                with TestClient(app):
                    pass

if __name__ == "__main__":
    unittest.main()

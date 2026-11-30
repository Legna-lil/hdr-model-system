import io
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

from fastapi.testclient import TestClient
from PIL import Image, ImageDraw

from api.main import app
from mnist_lenet.data import build_dataloaders
from mnist_lenet.training_config import to_yaml_config


def digit_image(label, variant):
    """A 28×28 grayscale PNG: bright strokes on a dark background, unique per (label, variant)."""
    image = Image.new("L", (28, 28), 0)
    draw = ImageDraw.Draw(image)
    points = [(6, 20), (9 + label, 5), (15, 9), (22, 21)]
    draw.line(points, fill=255, width=1 + (variant % 3))
    draw.point((variant % 28, 27), fill=255)
    output = io.BytesIO()
    image.save(output, "PNG")
    return output.getvalue()


def dataset_zip(*, prefix="", missing=None, extra=None):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as archive:
        for label in range(10):
            if label != missing:
                for variant in range(3):
                    archive.writestr(f"{prefix}{label}/{variant}.png", digit_image(label, variant))
        for name, value in (extra or {}).items():
            archive.writestr(name, value)
    return output.getvalue()


def layout_zip(*, train_counts, test_counts=None):
    """Explicit train/test folders when test_counts is given, flat 0–9 folders otherwise."""
    def count(values, label):
        return values[label] if values and label < len(values) else 0

    output = io.BytesIO()
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as archive:
        for label in range(10):
            if test_counts is None:
                for index in range(count(train_counts, label)):
                    archive.writestr(f"{label}/{index}.png", digit_image(label, index))
            else:
                for index in range(count(train_counts, label)):
                    archive.writestr(f"train/{label}/{index}.png", digit_image(label, index))
                for index in range(count(test_counts, label)):
                    archive.writestr(f"test/{label}/{index}.png", digit_image(label, index + 20))
    return output.getvalue()


class UploadedDatasetTests(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[1] / ".runtime/tmp"
        temporary = tempfile.TemporaryDirectory(dir=root)
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name) / "uploads"
        env = patch.dict(os.environ, {"HDR_DATASETS_ROOT": str(self.root)})
        env.start()
        self.addCleanup(env.stop)
        self.client = TestClient(app)
        self.addCleanup(self.client.close)

    def upload(self, content, validate=True, owner=7, name="自己的手写数字"):
        return self.client.post("/training/datasets", data={
            "ownerId": str(owner), "name": name, "validateOnly": str(validate).lower()
        }, files={"file": ("digits.zip", content, "application/zip")})

    def options(self, owner=None):
        return self.client.get("/training/options", params={} if owner is None else {"ownerId": owner}).json()

    def test_preflight_does_not_store_and_import_is_shared_persistent_and_trainable(self):
        content = dataset_zip(prefix="我的数据集/", extra={"我的数据集/0/copy.png": digit_image(0, 0)})
        response = self.upload(content)
        self.assertEqual(response.status_code, 200, response.text)
        preview = response.json()
        self.assertIsNone(preview["datasetId"])
        self.assertEqual(preview["classCounts"], [3] * 10)
        self.assertEqual((preview["trainCount"], preview["validationCount"], preview["duplicateCount"]), (20, 10, 1))
        self.assertEqual(preview["splitMode"], "auto")
        self.assertEqual([image["label"] for image in preview["previews"]], list(range(10)))
        self.assertFalse(self.root.exists())

        response = self.upload(content, validate=False)
        self.assertEqual(response.status_code, 200, response.text)
        saved = response.json()
        identifier = saved["datasetId"]
        self.assertRegex(identifier, r"^custom_[0-9a-f]{32}$")
        self.assertEqual(saved["datasetVersion"], preview["datasetVersion"])
        self.assertEqual(self.upload(content, validate=False).json()["datasetId"], identifier)
        self.assertEqual([path.name for path in self.root.iterdir()], [identifier])

        options = self.options(7)
        metadata = next(item for item in options["datasets"] if item["datasetId"] == identifier)
        self.assertEqual(metadata["source"], "upload")
        self.assertEqual(metadata["supportedSplits"], ["train", "validation"])
        self.assertEqual(metadata["availability"], "available")
        self.assertTrue(metadata["trainable"])
        self.assertEqual({item["modelType"] for item in options["compatibility"] if
                          item["datasetId"] == identifier and item["compatible"]}, {"lenet", "small_cnn"})
        # Administrators own the storage; every signed-in account can train on it.
        for owner in (None, 8):
            self.assertIn(identifier, [item["datasetId"] for item in self.options(owner)["datasets"]])
        parameters = {**options["defaults"], "datasetId": identifier, "epochs": 1, "batchSize": 4}
        cfg = to_yaml_config(parameters, owner_id=8)
        self.assertEqual(cfg["data"]["dataset_version"], saved["datasetVersion"])
        train, validation = build_dataloaders(cfg)
        self.assertEqual((len(train.dataset), len(validation.dataset)), (20, 10))
        images, labels = next(iter(train))
        self.assertEqual(tuple(images.shape), (4, 1, 28, 28))
        self.assertEqual(sorted(validation.dataset.tensors[1].tolist()), list(range(10)))
        self.assertTrue(all(0 <= label <= 9 for label in labels.tolist()))

    def test_rejects_missing_invalid_conflicting_or_excessive_data_without_saving(self):
        cases = [
            (dataset_zip(missing=7), "缺少数字 7", 400),
            (dataset_zip(extra={"3/broken.jpg": b"invalid"}), "broken.jpg", 400),
            (dataset_zip(extra={"3/conflict.png": digit_image(8, 0)}), "标签冲突", 400),
            (dataset_zip(extra={"unlabelled.png": digit_image(1, 0)}), "目录结构", 400),
            (dataset_zip(extra={"3/mislabeled.jpg": digit_image(3, 0)}), "mislabeled.jpg", 400),
            (b"not a zip", "ZIP", 400),
            (b" " * (10 * 1024 * 1024 + 1), "10 MiB", 413),
        ]
        for content, message, status in cases:
            with self.subTest(message=message):
                response = self.upload(content, validate=False)
                self.assertEqual(response.status_code, status, response.text)
                self.assertIn(message, response.json()["detail"])
        self.assertFalse(self.root.exists())

    def test_enforces_the_28x28_grayscale_png_standard(self):
        def canvas(width, height, mode="L", fill=0):
            output = io.BytesIO()
            Image.new(mode, (width, height), fill).save(output, "PNG")
            return output.getvalue()

        jpeg = io.BytesIO()
        Image.open(io.BytesIO(digit_image(5, 4))).convert("L").save(jpeg, "JPEG", quality=95)
        cases = [
            (dataset_zip(extra={"5/extra.jpg": jpeg.getvalue()}), "PNG"),
            (dataset_zip(extra={"5/tall.png": canvas(28, 29)}), "28×28"),
            (dataset_zip(extra={"5/color.png": canvas(28, 28, "RGB", (255, 255, 255))}), "灰度"),
        ]
        for content, message in cases:
            with self.subTest(message=message):
                response = self.upload(content)
                self.assertEqual(response.status_code, 400, response.text)
                self.assertIn(message, response.json()["detail"])

        # A white-background black-digit canvas is accepted and inverted losslessly.
        glyph = Image.open(io.BytesIO(digit_image(5, 4)))
        inverted = Image.eval(glyph, lambda value: 255 - value)
        inverted = inverted.convert("L")
        output = io.BytesIO()
        inverted.save(output, "PNG")
        response = self.upload(dataset_zip(extra={"5/inverted.png": output.getvalue()}))
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(response.json()["classCounts"][5], 4)

    def test_explicit_train_test_folders_are_kept(self):
        content = layout_zip(train_counts=[3] * 10, test_counts=[2] * 10)
        preview = self.upload(content)
        self.assertEqual(preview.status_code, 200, preview.text)
        body = preview.json()
        self.assertEqual(body["splitMode"], "explicit")
        self.assertEqual((body["trainCount"], body["validationCount"]), (30, 20))
        self.assertEqual(body["classCounts"], [5] * 10)

        saved = self.upload(content, validate=False).json()
        options = self.options(7)
        metadata = next(item for item in options["datasets"] if item["datasetId"] == saved["datasetId"])
        self.assertEqual(metadata["splitMode"], "explicit")
        parameters = {**options["defaults"], "datasetId": saved["datasetId"], "epochs": 1, "batchSize": 4}
        train, validation = build_dataloaders(to_yaml_config(parameters, owner_id=7))
        self.assertEqual((len(train.dataset), len(validation.dataset)), (30, 20))

    def test_requires_twenty_images_and_every_digit(self):
        nineteen = self.upload(layout_zip(train_counts=[1] * 9 + [0], test_counts=[1] * 9 + [1]))
        self.assertEqual(nineteen.status_code, 400, nineteen.text)
        self.assertIn("至少需要 20", nineteen.json()["detail"])

        missing_digit = self.upload(layout_zip(train_counts=[11] + [1] * 8, test_counts=[1] * 9))
        self.assertEqual(missing_digit.status_code, 400, missing_digit.text)
        self.assertIn("缺少数字 9", missing_digit.json()["detail"])

        missing_train_digit = self.upload(layout_zip(train_counts=[1] * 9, test_counts=[2] * 10))
        self.assertEqual(missing_train_digit.status_code, 400, missing_train_digit.text)
        self.assertIn("训练集缺少数字 9", missing_train_digit.json()["detail"])

        accepted = self.upload(layout_zip(train_counts=[1] * 10, test_counts=[1] * 10))
        self.assertEqual(accepted.status_code, 200, accepted.text)
        self.assertEqual((accepted.json()["trainCount"], accepted.json()["validationCount"]), (10, 10))

    def test_flat_layout_auto_split_keeps_single_images_in_train(self):
        counts = [11] + [1] * 9
        preview = self.upload(layout_zip(train_counts=counts))
        self.assertEqual(preview.status_code, 200, preview.text)
        body = preview.json()
        self.assertEqual(body["splitMode"], "auto")
        self.assertEqual(body["trainCount"], 18)
        self.assertEqual(body["validationCount"], 2)
        self.assertEqual(body["classCounts"], counts)

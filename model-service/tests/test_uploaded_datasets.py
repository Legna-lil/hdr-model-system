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
    image = Image.new("RGB", (48, 48), "white")
    points = [(9, 33), (17 + label, 7), (28, 12 + variant), (37, 34 - label)]
    ImageDraw.Draw(image).line(points, fill="black", width=2 + variant)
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

    def test_preflight_does_not_store_and_import_is_private_persistent_and_trainable(self):
        content = dataset_zip(prefix="我的数据集/", extra={"我的数据集/0/copy.png": digit_image(0, 0)})
        response = self.upload(content)
        self.assertEqual(response.status_code, 200, response.text)
        preview = response.json()
        self.assertIsNone(preview["datasetId"])
        self.assertEqual(preview["classCounts"], [3] * 10)
        self.assertEqual((preview["trainCount"], preview["validationCount"], preview["duplicateCount"]), (20, 10, 1))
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
        self.assertEqual({item["modelType"] for item in options["compatibility"] if
                          item["datasetId"] == identifier and item["compatible"]}, {"lenet", "small_cnn"})
        for owner in (None, 8):
            self.assertNotIn(identifier, [item["datasetId"] for item in self.options(owner)["datasets"]])
        parameters = {**options["defaults"], "datasetId": identifier, "epochs": 1, "batchSize": 4}
        with self.assertRaisesRegex(ValueError, "无权"):
            to_yaml_config(parameters, owner_id=8)
        cfg = to_yaml_config(parameters, owner_id=7)
        self.assertEqual(cfg["data"]["dataset_version"], saved["datasetVersion"])
        train, validation = build_dataloaders(cfg)
        self.assertEqual((len(train.dataset), len(validation.dataset)), (20, 10))
        images, labels = next(iter(train))
        self.assertEqual(tuple(images.shape), (4, 1, 28, 28))
        self.assertEqual(sorted(validation.dataset.tensors[1].tolist()), list(range(10)))
        self.assertTrue(all(0 <= label <= 9 for label in labels.tolist()))

    def test_rejects_missing_invalid_conflicting_or_excessive_data_without_saving(self):
        cases = [
            (dataset_zip(missing=7), "类别 7", 400),
            (dataset_zip(extra={"3/broken.jpg": b"invalid"}), "broken.jpg", 400),
            (dataset_zip(extra={"3/conflict.png": digit_image(8, 0)}), "标签冲突", 400),
            (dataset_zip(extra={"unlabelled.png": digit_image(1, 0)}), "目录", 400),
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

    def test_preflight_accepts_real_jpeg_alongside_png(self):
        jpeg = io.BytesIO()
        with Image.open(io.BytesIO(digit_image(5, 4))) as image:
            image.save(jpeg, "JPEG", quality=95)
        response = self.upload(dataset_zip(extra={"5/extra.JPEG": jpeg.getvalue()}))
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(response.json()["classCounts"][5], 4)
        self.assertFalse(self.root.exists())

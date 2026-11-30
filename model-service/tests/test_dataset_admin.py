import hashlib
import io
import os
from pathlib import Path
import shutil
import tempfile
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient
import numpy as np
from PIL import Image

from api.main import app
from tests.test_uploaded_datasets import dataset_zip, digit_image


def blank_image():
    output = io.BytesIO()
    Image.new("L", (28, 28), 255).save(output, "PNG")
    return output.getvalue()


class DatasetAdminTests(unittest.TestCase):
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
        response = self.client.post("/training/datasets", data={
            "ownerId": "7", "name": "管理用数据集", "validateOnly": "false",
        }, files={"file": ("digits.zip", dataset_zip(), "application/zip")})
        self.assertEqual(response.status_code, 200, response.text)
        self.dataset = response.json()["datasetId"]
        self.folder = self.root / self.dataset

    def images(self, dataset=None, **params):
        query = {"split": params.pop("split", "train"), "page": params.pop("page", 1),
                 "size": params.pop("size", 100), "label": params.pop("label", "all")}
        return self.client.get(f"/admin/datasets/{dataset or self.dataset}/images", params=query)

    def add(self, split, label, *payloads, dataset=None):
        files = [("files", (f"extra-{index}.png", payload, "image/png"))
                 for index, payload in enumerate(payloads)]
        return self.client.post(f"/admin/datasets/{dataset or self.dataset}/images",
                                data={"split": split, "label": str(label)}, files=files)

    def remove(self, split, names, dataset=None):
        return self.client.request("DELETE", f"/admin/datasets/{dataset or self.dataset}/images",
                                   json={"split": split, "names": names})

    def summary(self, dataset=None):
        listing = self.client.get("/admin/datasets").json()
        return next(item for item in listing if item["datasetId"] == (dataset or self.dataset))

    def pack_lengths(self, folder=None):
        folder = folder or self.folder
        with np.load(folder / "train.npz") as pack:
            train = int(pack["images"].shape[0])
        with np.load(folder / "validation.npz") as pack:
            validation = int(pack["images"].shape[0])
        return train, validation

    def test_import_stores_label_folders_and_pages_them(self):
        self.assertEqual(len(list((self.folder / "images/train/0").glob("*.png"))), 2)
        self.assertEqual(len(list((self.folder / "images/validation/0").glob("*.png"))), 1)
        page = self.images(size=100).json()
        self.assertEqual(page["total"], 20)
        self.assertEqual(page["classCounts"], [2] * 10)
        self.assertEqual({item["label"] for item in page["items"]}, set(range(10)))
        self.assertTrue(page["items"][0]["thumbnailBase64"])
        self.assertTrue(page["items"][0]["name"].endswith(".png"))
        filtered = self.images(label="4").json()
        self.assertEqual(filtered["total"], 2)
        self.assertEqual({item["label"] for item in filtered["items"]}, {4})
        second = self.images(page=3, size=5).json()
        self.assertEqual((second["page"], second["size"], len(second["items"])), (3, 5, 5))
        summary = self.summary()
        self.assertTrue(summary["trainable"])
        self.assertEqual(summary["splitMode"], "auto")
        self.assertEqual(summary["imageCount"], 30)

    def test_adds_single_and_batch_images_and_rebuilds_the_pack(self):
        single = self.add("test", 3, digit_image(3, 9))
        self.assertEqual(single.status_code, 200, single.text)
        self.assertEqual(single.json()["added"], 1)
        self.assertEqual(single.json()["validationCount"], 11)
        self.assertTrue(single.json()["trainable"])
        self.assertEqual(self.pack_lengths(), (20, 11))
        self.assertEqual(len(list((self.folder / "images/validation/3").glob("*.png"))), 2)

        batch = self.add("train", 5, digit_image(5, 7), digit_image(5, 8))
        self.assertEqual(batch.status_code, 200, batch.text)
        self.assertEqual(batch.json()["added"], 2)
        self.assertEqual(batch.json()["trainCount"], 22)
        self.assertEqual(self.pack_lengths(), (22, 11))

        duplicate = self.add("train", 5, digit_image(5, 7))
        self.assertEqual(duplicate.json()["added"], 0)
        self.assertEqual(duplicate.json()["duplicates"], 1)

        conflict = self.add("train", 6, digit_image(3, 9))
        self.assertEqual(conflict.status_code, 400)
        self.assertIn("标签冲突", conflict.json()["detail"])

        for invalid in (blank_image(), b"not an image"):
            rejected = self.add("train", 1, invalid)
            self.assertEqual(rejected.status_code, 400, rejected.text)
        self.assertEqual(self.pack_lengths(), (22, 11))

    def test_deleting_images_can_make_a_dataset_untrainable_again(self):
        last_validation = self.images(split="test", label="3").json()["items"][0]["name"]
        self.assertEqual(self.remove("test", [last_validation]).status_code, 200)
        self.assertFalse(any((self.folder / "images/validation/3").iterdir()))
        self.assertTrue(self.summary()["trainable"])

        train_names = [item["name"] for item in self.images(label="0").json()["items"]]
        self.assertEqual(len(train_names), 2)
        deleted = self.remove("train", train_names)
        self.assertEqual(deleted.status_code, 200, deleted.text)
        self.assertEqual(deleted.json()["deleted"], 2)
        summary = self.summary()
        self.assertFalse(summary["trainable"])
        self.assertIn("训练集缺少数字 0", summary["reasons"])
        self.assertFalse((self.folder / "train.npz").exists())
        options = self.client.get("/training/options", params={"ownerId": 9}).json()
        metadata = next(item for item in options["datasets"] if item["datasetId"] == self.dataset)
        self.assertEqual(metadata["availability"], "unavailable")

        for bad in ("../x.png", "deadbeefdeadbeef.png"):
            self.assertEqual(self.remove("train", [bad]).status_code, 400)

    def test_creates_empty_dataset_and_fills_it_to_trainable(self):
        created = self.client.post("/admin/datasets", json={"name": "课堂演示集", "ownerId": 7})
        self.assertEqual(created.status_code, 201, created.text)
        data = created.json()
        identifier = data["datasetId"]
        self.assertFalse(data["trainable"])
        self.assertEqual(data["imageCount"], 0)
        self.assertIn("数据集为空", data["reasons"])
        self.assertTrue((self.root / identifier / "images/train/0").is_dir())

        duplicate = self.client.post("/admin/datasets", json={"name": "课堂演示集", "ownerId": 7})
        self.assertEqual(duplicate.status_code, 400)
        self.assertIn("同名", duplicate.json()["detail"])

        for label in range(10):
            self.assertEqual(self.add("train", label, digit_image(label, 7), dataset=identifier).status_code, 200)
            self.assertEqual(self.add("test", label, digit_image(label, 8), dataset=identifier).status_code, 200)
        summary = self.summary(identifier)
        self.assertTrue(summary["trainable"], summary)
        self.assertEqual(summary["imageCount"], 20)
        self.assertEqual(summary["validationCount"], 10)
        self.assertEqual(self.pack_lengths(self.root / identifier), (10, 10))

        options = self.client.get("/training/options", params={"ownerId": 9}).json()
        metadata = next(item for item in options["datasets"] if item["datasetId"] == identifier)
        self.assertEqual(metadata["availability"], "available")

    def test_rejects_unknown_datasets_and_invalid_queries(self):
        self.assertEqual(self.client.get("/admin/datasets/custom_" + "0" * 32 + "/images").status_code, 404)
        self.assertEqual(self.client.get("/admin/datasets/not-a-dataset/images").status_code, 400)
        for query in ({"split": "dev"}, {"page": 0}, {"size": 0}, {"size": 201}, {"label": "x"}):
            self.assertEqual(self.images(**query).status_code, 400, query)

    def test_legacy_dataset_without_image_folders_is_materialized(self):
        legacy = "custom_" + hashlib.sha256(b"legacy-dataset").hexdigest()[:32]
        staging = self.root / legacy
        staging.mkdir()
        for name in ("index.json", "train.npz", "validation.npz"):
            shutil.copy2(self.folder / name, staging / name)
        self.assertFalse((staging / "images").exists())
        page = self.client.get(f"/admin/datasets/{legacy}/images", params={"split": "train", "size": 100})
        self.assertEqual(page.status_code, 200, page.text)
        self.assertEqual(page.json()["total"], 20)
        self.assertTrue((staging / "images/train/0").is_dir())
        self.assertEqual(len(list((staging / "images/train/0").glob("*.png"))), 2)

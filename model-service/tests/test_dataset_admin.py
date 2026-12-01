import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient
import numpy as np
from PIL import Image

from api.main import app
from mnist_lenet.uploaded_datasets import _image_name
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
        with np.load(folder / "pool.npz") as pack:
            return len(pack["images"])

    def test_import_stores_label_folders_and_pages_them(self):
        self.assertEqual(len(list((self.folder / "images/pool/0").glob("*.png"))), 3)
        page = self.images(size=100).json()
        self.assertEqual(page["total"], 30)
        self.assertEqual(page["classCounts"], [3] * 10)
        self.assertEqual({item["label"] for item in page["items"]}, set(range(10)))
        self.assertTrue(page["items"][0]["thumbnailBase64"])
        self.assertTrue(page["items"][0]["name"].endswith(".png"))
        filtered = self.images(label="4").json()
        self.assertEqual(filtered["total"], 3)
        self.assertEqual({item["label"] for item in filtered["items"]}, {4})
        second = self.images(page=3, size=5).json()
        self.assertEqual((second["page"], second["size"], len(second["items"])), (3, 5, 5))
        summary = self.summary()
        self.assertTrue(summary["trainable"])
        self.assertEqual(summary["splitMode"], "pool")
        self.assertEqual(summary["imageCount"], 30)

    def test_adds_single_and_batch_images_and_rebuilds_the_pack(self):
        single = self.add("test", 3, digit_image(3, 9))
        self.assertEqual(single.status_code, 200, single.text)
        self.assertEqual(single.json()["added"], 1)
        self.assertEqual(single.json()["sampleCount"], 31)
        self.assertTrue(single.json()["trainable"])
        self.assertEqual(self.pack_lengths(), 31)
        self.assertEqual(len(list((self.folder / "images/pool/3").glob("*.png"))), 4)

        batch = self.add("train", 5, digit_image(5, 7), digit_image(5, 8))
        self.assertEqual(batch.status_code, 200, batch.text)
        self.assertEqual(batch.json()["added"], 2)
        self.assertEqual(batch.json()["trainCount"], 33)
        self.assertEqual(self.pack_lengths(), 33)

        duplicate = self.add("train", 5, digit_image(5, 7))
        self.assertEqual(duplicate.json()["added"], 0)
        self.assertEqual(duplicate.json()["duplicates"], 1)

        conflict = self.add("train", 6, digit_image(3, 9))
        self.assertEqual(conflict.status_code, 400)
        self.assertIn("标签冲突", conflict.json()["detail"])

        for invalid in (blank_image(), b"not an image"):
            rejected = self.add("train", 1, invalid)
            self.assertEqual(rejected.status_code, 400, rejected.text)
        self.assertEqual(self.pack_lengths(), 33)

    def test_deleting_images_can_make_a_dataset_untrainable_again(self):
        page = self.client.get(f"/admin/datasets/{self.dataset}/images", params={"size": 100}).json()
        names = [item["name"] for item in page["items"]]
        deleted = self.client.request("DELETE", f"/admin/datasets/{self.dataset}/images", json={"names": names[:20]})
        self.assertEqual(deleted.status_code, 200, deleted.text)
        self.assertEqual(deleted.json()["deleted"], 20)
        summary = self.summary()
        self.assertEqual(summary["sampleCount"], 10)
        self.assertFalse(summary["trainable"])
        self.assertIn("至少需要 11", summary["reasons"][0])
        self.assertFalse((self.folder / "pool.npz").exists())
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
        self.assertTrue((self.root / identifier / "images/pool").is_dir())

        duplicate = self.client.post("/admin/datasets", json={"name": "课堂演示集", "ownerId": 7})
        self.assertEqual(duplicate.status_code, 400)
        self.assertIn("同名", duplicate.json()["detail"])

        for first in (0, 6):
            files = [("files", (f"{index}.png", digit_image(0, index), "image/png"))
                     for index in range(first, min(first + 6, 11))]
            result = self.client.post(f"/admin/datasets/{identifier}/images", data={"label": 0}, files=files)
            self.assertEqual(result.status_code, 200, result.text)
        summary = self.summary(identifier)
        self.assertTrue(summary["trainable"], summary)
        self.assertEqual(summary["imageCount"], 11)
        self.assertEqual(summary["validationCount"], 0)
        self.assertEqual(self.pack_lengths(self.root / identifier), 11)

        options = self.client.get("/training/options", params={"ownerId": 9}).json()
        metadata = next(item for item in options["datasets"] if item["datasetId"] == identifier)
        self.assertEqual(metadata["availability"], "available")

    def test_rejects_unknown_datasets_and_invalid_queries(self):
        self.assertEqual(self.client.get("/admin/datasets/custom_" + "0" * 32 + "/images").status_code, 404)
        self.assertEqual(self.client.get("/admin/datasets/not-a-dataset/images").status_code, 400)
        for query in ({"split": "dev"}, {"page": 0}, {"size": 0}, {"size": 201}, {"label": "x"}):
            self.assertEqual(self.images(**query).status_code, 400, query)

    def test_legacy_packs_and_existing_image_folders_are_combined(self):
        for with_images in (True, False):
            with self.subTest(with_images=with_images):
                legacy = "custom_" + ("a" if with_images else "b") * 32
                staging = self.root / legacy
                staging.mkdir()
                index_path = self.folder / "index.json"
                manifest = json.loads(index_path.read_text(encoding="utf-8"))
                manifest["metadata"].update(datasetId=legacy, splitMode="explicit", datasetVersion="legacy")
                (staging / "index.json").write_text(json.dumps(manifest), encoding="utf-8")
                for split, indices in (("train", range(7)), ("validation", range(7, 11))):
                    images = [digit_image(0, index) for index in indices]
                    pixels = [np.array(Image.open(io.BytesIO(png))) for png in images]
                    if with_images:
                        folder = staging / "images" / split / "0"
                        folder.mkdir(parents=True)
                        for raw, image in zip(images, pixels):
                            (folder / _image_name(image)).write_bytes(raw)
                    else:
                        np.savez_compressed(staging / f"{split}.npz", images=pixels, labels=np.zeros(len(pixels), dtype=np.int64))
                page = self.images(dataset=legacy).json()
                self.assertEqual(page["total"], 11)
                self.assertEqual(self.pack_lengths(staging), 11)
                self.assertEqual(self.summary(legacy)["imageCount"], 11)

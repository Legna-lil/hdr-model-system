import json
from pathlib import Path
import tempfile
import unittest

from fastapi import HTTPException
from fastapi.testclient import TestClient
import yaml
from api.main import app

ROOT = Path(__file__).resolve().parents[1]


class ExperimentApiTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.context = TestClient(app)
        cls.client = cls.context.__enter__()

    @classmethod
    def tearDownClass(cls):
        cls.context.__exit__(None, None, None)

    def test_real_list_detail_and_model_match_files(self):
        response = self.client.get("/experiments")
        self.assertEqual(response.status_code, 200, response.text)
        self.assertIn("lenet_mnist", [row["id"] for row in response.json()])
        detail = self.client.get("/experiments/lenet_mnist").json()
        original = json.loads((ROOT / "runs/lenet_mnist/history.json").read_text(encoding="utf-8"))
        self.assertEqual(detail["epochCount"], len(original["epoch"]))
        self.assertEqual(detail["epochs"], original["epoch"])
        self.assertEqual(detail["bestAccuracy"], max(original["test_acc"]))
        best_index = original["test_acc"].index(max(original["test_acc"]))
        self.assertEqual(detail["bestEpoch"], original["epoch"][best_index])
        self.assertEqual(detail["kind"], "historical")
        for i, row in enumerate(detail["metrics"]):
            for actual, source in [("trainLoss", "train_loss"), ("trainAccuracy", "train_acc"),
                                   ("testLoss", "test_loss"), ("testAccuracy", "test_acc"), ("learningRate", "lr")]:
                self.assertEqual(row[actual], original[source][i])
        models = self.client.get("/models")
        self.assertEqual(models.status_code, 200)
        model = next(model for model in models.json() if model['id'] == 'lenet-mnist-001')
        self.assertEqual(model["id"], self.client.get("/health").json()["modelId"])
        self.assertTrue(model["active"])
        self.assertEqual(model["datasetId"], "mnist")
        self.assertIsNone(model["version"])
        self.assertIsNone(model["trainedAt"])
        self.assertEqual([w["fileName"] for w in model["weights"] if w["active"]], ["best_model.pth"])
        self.assertEqual(len(model["weights"]), 4)
        self.assertNotIn("D:", json.dumps(model))

    def test_missing_registered_files_return_explicit_api_errors(self):
        from api.experiments import ExperimentRepository
        from unittest.mock import patch
        with tempfile.TemporaryDirectory(dir=ROOT / ".runtime/tmp") as directory:
            with patch("api.main.experiments", ExperimentRepository(Path(directory))):
                for path in ("/experiments", "/experiments/lenet_mnist", "/models"):
                    self.assertEqual(self.client.get(path).status_code, 503)

    def test_invalid_and_unknown_ids_do_not_access_arbitrary_paths(self):
        self.assertEqual(self.client.get("/experiments/unknown").status_code, 404)
        for identifier in ("bad.id", "%2e%2e", "config.yaml"):
            self.assertIn(self.client.get("/experiments/" + identifier).status_code, (400, 404))


class ExperimentFileTests(unittest.TestCase):
    def setUp(self):
        from api.experiments import ExperimentRepository
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / ".runtime/tmp")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.directory = self.root / "lenet_mnist"
        self.directory.mkdir()
        self.config = {"experiment": {"name": "fixture"}, "model": {"name": "lenet"},
                       "training": {"epochs": 3, "lr": 0.01}, "data": {"batch_size": 8}}
        self.history = {"epoch": [1, 2, 3], "train_loss": [0.9, 0.5, 0.3],
                        "test_loss": [0.8, 0.4, 0.35], "test_acc": [80.0, 92.5, 91.0]}
        self.repository = ExperimentRepository(self.root)
        self.write()

    def write(self):
        (self.directory / "config.yaml").write_text(yaml.safe_dump(self.config), encoding="utf-8")
        (self.directory / "history.json").write_text(json.dumps(self.history), encoding="utf-8")

    def test_model_catalog_displays_named_models_under_their_original_ids(self):
        mnist_id = 'train_c8c9a67979084880a6e8d8239818113c'
        emnist_id = 'train_4b8f534603364a22a7d3c59e583b14a3'
        new_id = 'train_' + 'b' * 32
        for run_id, dataset_id, name in (
            (mnist_id, 'mnist', None),
            (emnist_id, 'emnist_mnist', 'LeNet-EMNIST-v1'),
            (new_id, 'mnist', 'My next model'),
        ):
            run = self.root / 'online' / run_id
            run.mkdir(parents=True)
            config = {**self.config, 'model': {'name': 'lenet', 'display_name': name}}
            (run / 'config.yaml').write_text(yaml.safe_dump(config), encoding='utf-8')
            (run / 'history.json').write_text(json.dumps(self.history), encoding='utf-8')
            (run / 'state.json').write_text(json.dumps({'status': 'SUCCEEDED', 'datasetName': dataset_id,
                'parameters': {'datasetId': dataset_id}, 'finishedAt': None, 'name': 'fixture', 'ownerId': 1}),
                encoding='utf-8')

        self.assertEqual({row['id']: row['name'] for row in self.repository.models()}, {
            'lenet-mnist-001': 'lenet-mnist-001',
            'model-' + mnist_id: 'lenet-mnist-002',
            'model-' + emnist_id: 'lenet-emnist-v1',
            'model-' + new_id: 'My next model',
        })

    def test_deleted_online_weights_cannot_be_loaded_but_experiment_remains(self):
        from unittest.mock import patch
        from fastapi import HTTPException
        from api.main import selected_predictor
        run_id = 'train_' + 'a' * 32
        run = self.root / 'online' / run_id
        run.mkdir(parents=True)
        for name in ('config.yaml', 'history.json'):
            (run / name).write_bytes((self.directory / name).read_bytes())
        (run / 'state.json').write_text(json.dumps({'status': 'SUCCEEDED', 'datasetName': 'MNIST',
            'parameters': {'datasetId': 'mnist'}, 'finishedAt': None, 'name': 'fixture', 'ownerId': 1}), encoding='utf-8')
        model_id = 'model-' + run_id
        self.assertIn(model_id, [row['id'] for row in self.repository.models()])
        (run / '.model-deleted').touch()
        self.assertNotIn(model_id, [row['id'] for row in self.repository.models()])
        self.assertEqual(self.repository.detail(run_id)['bestAccuracy'], 92.5)
        with patch('api.main.experiments', self.repository), patch('api.main.Predictor') as load:
            with self.assertRaises(HTTPException) as ctx:
                selected_predictor(None, model_id)
            self.assertEqual(ctx.exception.status_code, 404)
            load.assert_not_called()

    def test_dynamic_epoch_count_and_missing_optional_values(self):
        detail = self.repository.detail("lenet_mnist")
        self.assertEqual(detail["epochCount"], 3)
        self.assertEqual(detail["bestAccuracy"], 92.5)
        self.assertEqual(detail["bestEpoch"], 2)
        self.assertIsNone(detail["metrics"][0]["learningRate"])
        self.assertIsNone(detail["metrics"][0]["trainAccuracy"])
        self.assertIsNone(detail["logs"])
        self.assertTrue(all(not weight["exists"] for weight in detail["weights"]))

    def test_empty_registered_catalog_returns_empty_lists(self):
        from api.experiments import ExperimentRepository
        empty = self.root / "empty-runs"
        empty.mkdir()
        repository = ExperimentRepository(empty)
        from unittest.mock import patch
        with patch.dict("api.experiments.EXPERIMENTS", {}, clear=True):
            self.assertEqual(repository.list(), [])
            self.assertEqual(repository.models(), [])

    def test_missing_registered_directory_is_an_error_not_zero_models(self):
        from api.experiments import ExperimentRepository
        repository = ExperimentRepository(self.root / "missing-runs")
        for read in (repository.list, repository.models):
            with self.assertRaises(HTTPException) as raised:
                read()
            self.assertEqual(raised.exception.status_code, 503)

    def test_missing_test_accuracy_does_not_invent_best_metric(self):
        self.history.pop("test_acc")
        self.write()
        detail = self.repository.detail("lenet_mnist")
        self.assertIsNone(detail["bestAccuracy"])
        self.assertIsNone(detail["bestEpoch"])

    def test_missing_corrupt_and_mismatched_history_have_explicit_errors(self):
        for content in ("not json", '{"epoch":[1,2],"test_acc":[90]}', '{"epoch":[1],"test_acc":[NaN]}'):
            (self.directory / "history.json").write_text(content, encoding="utf-8")
            with self.assertRaises(HTTPException) as raised:
                self.repository.detail("lenet_mnist")
            self.assertEqual(raised.exception.status_code, 503)
        empty = self.root / "missing"
        empty.mkdir()
        from api.experiments import ExperimentRepository
        with self.assertRaises(HTTPException) as raised:
            ExperimentRepository(empty).detail("lenet_mnist")
        self.assertEqual(raised.exception.status_code, 503)

    def test_bad_config_and_invalid_id_are_rejected(self):
        (self.directory / "config.yaml").write_text("[bad", encoding="utf-8")
        with self.assertRaises(HTTPException) as raised:
            self.repository.detail("lenet_mnist")
        self.assertEqual(raised.exception.status_code, 503)
        for identifier in ("../", "..", "a/b", r"C:\secret", ""):
            with self.assertRaises(HTTPException) as raised:
                self.repository.detail(identifier)
            self.assertEqual(raised.exception.status_code, 400)

    def test_file_symlink_cannot_escape_experiment_directory(self):
        outside = self.root / "outside.json"
        outside.write_text(json.dumps(self.history), encoding="utf-8")
        target = self.directory / "history.json"
        try:
            target.rename(self.directory / "original-history.json")
            target.symlink_to(outside)
        except OSError:
            self.skipTest("Windows does not permit creating a test symlink")
        with self.assertRaises(HTTPException) as raised:
            self.repository.detail("lenet_mnist")
        self.assertEqual(raised.exception.status_code, 503)


if __name__ == "__main__":
    unittest.main()

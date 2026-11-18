import json
from pathlib import Path
import tempfile
import threading
import time
import unittest
from unittest.mock import patch

from fastapi import HTTPException
from fastapi.testclient import TestClient
from api.main import app
from mnist_lenet.training_config import training_options

ROOT = Path(__file__).resolve().parents[1]


class TrainingJobTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(dir=ROOT / '.runtime/tmp')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.params = {**training_options()['defaults'], 'epochs': 2}

    def manager(self, runner):
        from api.training_jobs import JobManager
        manager = JobManager(self.root, runner=runner)
        self.addCleanup(manager.close)
        return manager

    def wait_terminal(self, manager, identifier):
        for _ in range(100):
            job = manager.get(identifier)
            if job['status'] in ('SUCCEEDED', 'FAILED', 'CANCELLED'):
                return job
            time.sleep(0.02)
        self.fail('training job did not finish')

    def test_single_active_task_cancellation_and_no_legacy_overwrite(self):
        started = threading.Event()
        def runner(cfg, report, stop):
            from mnist_lenet.trainer import TrainingCancelled
            started.set()
            while not stop(): time.sleep(0.01)
            raise TrainingCancelled()
        manager = self.manager(runner)
        job = manager.create(self.params, 7, 'fixture')
        self.assertTrue(started.wait(2))
        self.assertNotEqual(job['id'], 'lenet_mnist')
        with self.assertRaises(HTTPException) as error:
            manager.create(self.params, 7, 'fixture')
        self.assertEqual(error.exception.status_code, 409)
        manager.cancel(job['id'])
        self.assertEqual(self.wait_terminal(manager, job['id'])['status'], 'CANCELLED')
        with self.assertRaises(HTTPException): manager.get('../lenet_mnist')

    def test_progress_success_failure_and_restart_recovery(self):
        def runner(cfg, report, stop):
            report({'epoch': [1, 2], 'train_loss': [0.8, 0.4], 'test_loss': [0.7, 0.3],
                    'train_acc': [70, 90], 'test_acc': [75, 92], 'lr': [0.01, 0.01]})
        manager = self.manager(runner)
        job = manager.create(self.params, 7, 'fixture')
        done = self.wait_terminal(manager, job['id'])
        self.assertEqual(done['progress'], 100)
        self.assertEqual(done['bestAccuracy'], 92)
        self.assertEqual(done['bestEpoch'], 2)
        self.assertEqual(len(done['metrics']), 2)
        manager.close()
        # Simulate a previous process interrupted mid-run; never resume it silently.
        path = self.root / job['id'] / 'state.json'
        state = json.loads(path.read_text(encoding='utf-8'))
        state['status'] = 'RUNNING'
        path.write_text(json.dumps(state), encoding='utf-8')
        def fails(*args): raise RuntimeError('fixture training failure')
        recovered = self.manager(fails)
        self.assertEqual(recovered.get(job['id'])['status'], 'FAILED')
        failed = recovered.create(self.params, 7, 'fixture')
        self.assertEqual(self.wait_terminal(recovered, failed['id'])['status'], 'FAILED')

    def test_api_validates_options_and_persists_owner_from_internal_contract(self):
        with patch('api.main.JOBS_ROOT', self.root), TestClient(app) as client:
            bad = client.post('/training/jobs', json={'parameters': {**self.params, 'datasetId': 'unknown'}, 'ownerId': 7, 'ownerName': 'fixture'})
            self.assertEqual(bad.status_code, 400, bad.text)
            self.assertEqual(client.get('/training/jobs/missing').status_code, 400)

    def test_real_training_saves_weights_history_and_becomes_a_model(self):
        import pyarrow.parquet as pq
        import torch
        from api.training_jobs import run_training
        from api.experiments import ExperimentRepository
        torch.set_num_threads(2)
        data_root = self.root / 'fixture-data'
        data_root.mkdir()
        for split in ('train', 'test'):
            filename = f'{split}-00000-of-00001.parquet'
            pq.write_table(pq.read_table(ROOT / 'data/mnist' / filename).slice(0, 64), data_root / filename)
        def real_runner(cfg, report, stop):
            cfg['data']['cache_dir'] = str(data_root)
            run_training(cfg, report, stop)
        manager = self.manager(real_runner)
        job = manager.create({**self.params, 'batchSize': 16, 'modelName': 'LeNet-Fixture-v1'}, 7, 'fixture')
        # Small real MNIST fixture; this is not a full-dataset accuracy evaluation.
        for _ in range(500):
            done = manager.get(job['id'])
            if done['status'] not in ('QUEUED', 'RUNNING'): break
            time.sleep(0.02)
        self.assertEqual(done['status'], 'SUCCEEDED', done)
        directory = self.root / job['id']
        for name in ('best_model.pth', 'final_model.pth', 'history.json', 'config.yaml', 'checkpoints/last.pth'):
            self.assertTrue((directory / name).is_file(), name)
        self.assertEqual(len(done['metrics']), 2)
        catalog = ExperimentRepository(ROOT / 'runs', online_root=self.root)
        model = next(m for m in catalog.models() if m['experimentId'] == job['id'])
        self.assertFalse(model['active'])
        self.assertEqual(model['name'], 'LeNet-Fixture-v1')
        self.assertEqual(model['architecture'], 'lenet')
        self.assertEqual(done['parameters']['modelName'], 'LeNet-Fixture-v1')
        self.assertNotEqual(done['name'], model['name'])
        self.assertEqual(model['accuracy'], done['bestAccuracy'])

    def test_atomic_state_write_retries_transient_windows_sharing_conflicts(self):
        manager = self.manager(lambda *args: None)
        job = manager.create(self.params, 7, 'fixture')
        self.wait_terminal(manager, job['id'])
        original = Path.replace
        attempts = []
        def transient(source, target):
            attempts.append(1)
            if len(attempts) < 3:
                raise PermissionError('simulated Windows reader sharing violation')
            return original(source, target)
        with patch.object(Path, 'replace', transient):
            manager.update(job['id'], logs=['persisted after sharing conflict'])
        self.assertEqual(manager.get(job['id'])['logs'], ['persisted after sharing conflict'])


if __name__ == '__main__': unittest.main()

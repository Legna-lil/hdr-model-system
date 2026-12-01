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
        self.assertIsNotNone(done.get('etaSeconds'))
        self.assertGreaterEqual(done['etaSeconds'], 0)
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

    def test_custom_five_fold_training_publishes_refit_and_aggregate_metrics(self):
        import io
        import torch
        from api.training_jobs import run_training
        from api.experiments import ExperimentRepository
        from mnist_lenet.uploaded_datasets import import_dataset
        from tests.test_uploaded_datasets import layout_zip

        torch.set_num_threads(2)
        with patch.dict('os.environ', {'HDR_DATASETS_ROOT': str(self.root / 'uploads')}):
            dataset = import_dataset(io.BytesIO(layout_zip(train_counts=[6, 5])), 'five-fold', 7, False)
            manager = self.manager(run_training)
            job = manager.create({**self.params, 'datasetId': dataset['datasetId'], 'epochs': 1, 'batchSize': 16,
                                  'validationStrategy': 'cross_validation_5'}, 7, 'fixture')
            manager.future.result(timeout=60)
            done = manager.get(job['id'])
            self.assertEqual(done['status'], 'SUCCEEDED', done.get('error'))
            directory = self.root / job['id']
            self.assertEqual(len(list((directory / 'folds').glob('*/history.json'))), 5)
            self.assertEqual(list((directory / 'folds').rglob('*.pth')), [])
            self.assertTrue((directory / 'final_model.pth').is_file())
            self.assertEqual(len(done['metrics']), 1)
            self.assertEqual(done['progress'], 100)
            self.assertTrue(any('全量训练' in log for log in done['logs']))
            fold_correct = sum(round(json.loads(path.read_text(encoding='utf-8'))['test_acc'][0] * size / 100)
                               for path, size in zip(sorted((directory / 'folds').glob('*/history.json')), (3, 2, 2, 2, 2)))
            self.assertAlmostEqual(done['metrics'][0]['testAccuracy'], fold_correct * 100 / 11)
            repo = ExperimentRepository(ROOT / 'runs', online_root=self.root)
            model = next(model for model in repo.models() if model['experimentId'] == job['id'])
            self.assertEqual(model['defaultWeight'], 'final_model.pth')
            weights = repo.model_weights(model['id'])
            self.assertEqual(weights['relative'], 'final_model.pth')
            from api.main import selected_predictor
            with patch('api.main.experiments', repo), torch.inference_mode():
                predictor = selected_predictor(None, model['id'])
                self.assertEqual(tuple(predictor.model(torch.zeros(1, 1, 28, 28)).shape), (1, 10))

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

    def test_pause_then_resume_continues_from_last_checkpoint(self):
        from mnist_lenet.trainer import TrainingPaused
        gate = threading.Event()
        calls = []
        def runner(cfg, report, stop):
            calls.append(getattr(stop, 'resume_from', None))
            if getattr(stop, 'resume_from', None):
                report({'epoch': [1, 2, 3, 4], 'train_loss': [0.8, 0.6, 0.5, 0.4], 'test_loss': [0.7, 0.6, 0.5, 0.4],
                        'train_acc': [70, 80, 88, 92], 'test_acc': [75, 84, 90, 93], 'lr': [0.01] * 4})
                return
            self.assertTrue(gate.wait(2))
            report({'epoch': [1, 2], 'train_loss': [0.8, 0.6], 'test_loss': [0.7, 0.6],
                    'train_acc': [70, 80], 'test_acc': [75, 84], 'lr': [0.01, 0.01]})
            directory = Path(cfg['experiment']['output_dir']) / cfg['experiment']['name'] / 'checkpoints'
            directory.mkdir(parents=True, exist_ok=True)
            (directory / 'last.pth').write_bytes(b'fixture-checkpoint')
            if stop.pause_requested():
                raise TrainingPaused()
        manager = self.manager(runner)
        job = manager.create(self.params, 7, 'fixture')
        for _ in range(200):
            if manager.get(job['id'])['status'] == 'RUNNING':
                break
            time.sleep(0.02)
        self.assertEqual(manager.pause(job['id'])['status'], 'PAUSING')
        gate.set()
        for _ in range(200):
            paused = manager.get(job['id'])
            if paused['status'] == 'PAUSED':
                break
            time.sleep(0.02)
        self.assertEqual(paused['status'], 'PAUSED', paused)
        self.assertEqual(paused['epochCount'], 2)
        resumed = manager.resume(job['id'])
        self.assertEqual(resumed['status'], 'QUEUED')
        for _ in range(200):
            done = manager.get(job['id'])
            if done['status'] in ('SUCCEEDED', 'FAILED'):
                break
            time.sleep(0.02)
        self.assertEqual(done['status'], 'SUCCEEDED', done)
        self.assertEqual(done['epochCount'], 4)
        self.assertEqual(done['bestAccuracy'], 93)
        self.assertIsNone(calls[0])
        self.assertIsNotNone(calls[1])
        with self.assertRaises(HTTPException) as error:
            manager.pause(job['id'])
        self.assertEqual(error.exception.status_code, 409)
        with self.assertRaises(HTTPException):
            manager.resume(job['id'])

    def test_finetune_uses_registered_model_weights_across_datasets(self):
        from api.training_jobs import JobManager
        weights = self.root / 'base-best.pth'
        weights.write_bytes(b'fixture-weights')
        dataset = {'value': 'mnist'}
        seen = {}
        def runner(cfg, report, stop):
            seen['init'] = getattr(stop, 'init_weights', None)
            report({'epoch': [1], 'train_loss': [0.5], 'test_loss': [0.5], 'train_acc': [90], 'test_acc': [90], 'lr': [0.01]})
        def resolver(model_id):
            return {'modelId': model_id, 'name': 'LeNet Fixture Base', 'architecture': 'lenet',
                    'datasetId': dataset['value'], 'experimentId': 'lenet_mnist',
                    'relative': 'best_model.pth', 'path': weights}
        manager = JobManager(self.root, runner=runner, resolver=resolver)
        self.addCleanup(manager.close)
        job = manager.create({**self.params, 'baseModelId': 'model-fixture-001'}, 7, 'fixture')
        self.assertEqual(job['baseModel']['name'], 'LeNet Fixture Base')
        self.assertEqual(job['parameters']['baseModelId'], 'model-fixture-001')
        done = self.wait_terminal(manager, job['id'])
        self.assertEqual(done['status'], 'SUCCEEDED')
        self.assertEqual(seen['init'], weights)
        blank = manager.create({**self.params, 'baseModelId': ''}, 7, 'fixture')
        self.assertIsNone(blank['baseModel'])
        self.assertEqual(self.wait_terminal(manager, blank['id'])['status'], 'SUCCEEDED')
        # Cross-dataset transfer is the point: MNIST weights continue on EMNIST.
        cross = manager.create({**self.params, 'datasetId': 'emnist_mnist', 'baseModelId': 'model-fixture-001'}, 7, 'fixture')
        self.assertEqual(cross['baseModel']['datasetId'], 'mnist')
        self.assertEqual(cross['parameters']['datasetId'], 'emnist_mnist')
        self.assertEqual(self.wait_terminal(manager, cross['id'])['status'], 'SUCCEEDED')

    def test_pause_stops_mid_epoch_and_resumes_remaining_batches(self):
        import pyarrow.parquet as pq
        import torch
        from mnist_lenet.data import build_dataloaders
        from mnist_lenet.models import build_model
        from mnist_lenet.trainer import Trainer, TrainingPaused
        from mnist_lenet.training_config import to_yaml_config
        from mnist_lenet.utils import set_seed
        torch.set_num_threads(2)
        data_root = self.root / 'pause-data'
        data_root.mkdir()
        for split in ('train', 'test'):
            name = f'{split}-00000-of-00001.parquet'
            pq.write_table(pq.read_table(ROOT / 'data/mnist' / name).slice(0, 64), data_root / name)
        cfg = to_yaml_config({**self.params, 'epochs': 2, 'batchSize': 16})
        cfg['experiment'].update(name='pause-fixture', output_dir=str(self.root))
        cfg['data'].update(cache_dir=str(data_root), allow_download=False, num_workers=0)
        cfg['device'] = 'cpu'
        set_seed(42)
        trainer = Trainer(cfg)
        calls = {'n': 0}
        def pause():
            calls['n'] += 1
            return calls['n'] > 1
        try:
            with self.assertRaises(TrainingPaused):
                trainer.fit(build_model('lenet', num_classes=10, dropout=0.3), *build_dataloaders(cfg), pause_requested=pause)
            pause_file = self.root / 'pause-fixture' / 'checkpoints' / 'pause.pth'
            self.assertTrue(pause_file.is_file())
            state = torch.load(pause_file, map_location='cpu')
            self.assertEqual(state['epoch'], 1)
            self.assertEqual(state['batch'], 1)
            self.assertEqual(state['partial']['total'], 16)
            resumed = Trainer(cfg)
            _, history = resumed.fit(build_model('lenet', num_classes=10, dropout=0.3),
                                     *build_dataloaders(cfg), resume_from=pause_file)
            self.assertEqual(history['epoch'], [1, 2])
        finally:
            for instance in (trainer, locals().get('resumed')):
                if instance:
                    for handler in instance.logger.handlers:
                        handler.close()
                    instance.logger.handlers.clear()

    def test_snapshot_saves_best_and_current_weights_while_running(self):
        import torch
        release = threading.Event()
        def runner(cfg, report, stop):
            root = Path(cfg['experiment']['output_dir']) / cfg['experiment']['name']
            (root / 'checkpoints').mkdir(parents=True, exist_ok=True)
            torch.save({'w': torch.tensor([1.0])}, root / 'best_model.pth')
            torch.save({'model': {'w': torch.tensor([2.0])}, 'epoch': 3, 'best_acc': 84.0, 'history': {}},
                       root / 'checkpoints' / 'last.pth')
            report({'epoch': [1, 2], 'train_loss': [0.8, 0.6], 'test_loss': [0.7, 0.6],
                    'train_acc': [70, 80], 'test_acc': [75, 84], 'lr': [0.01, 0.01]})
            release.wait(5)
        manager = self.manager(runner)
        job = manager.create(self.params, 7, 'fixture')
        for _ in range(200):
            if manager.get(job['id'])['epochCount'] >= 2:
                break
            time.sleep(0.02)
        best = manager.snapshot(job['id'], 'best')
        current = manager.snapshot(job['id'], 'current')
        self.assertEqual(best['source'], 'best')
        self.assertEqual(best['accuracy'], 84.0)
        self.assertEqual(current['source'], 'current')
        self.assertEqual(current['epoch'], 3)
        self.assertIsNone(current['accuracy'])
        directory = self.root / job['id']
        self.assertTrue((directory / best['file']).is_file())
        self.assertTrue((directory / current['file']).is_file())
        saved = torch.load(directory / current['file'], map_location='cpu')
        self.assertEqual(float(saved['w']), 2.0)
        self.assertEqual(len(manager.get(job['id'])['snapshots']), 2)
        from api.experiments import ExperimentRepository
        repository = ExperimentRepository(ROOT / 'runs', online_root=self.root)
        snapshot_id = f"model-{job['id']}-snap1"
        snapshot_model = next(model for model in repository.models() if model['id'] == snapshot_id)
        self.assertTrue(snapshot_model['snapshot'])
        self.assertIn('快照', snapshot_model['name'])
        self.assertEqual(snapshot_model['experimentId'], job['id'])
        resolved = repository.model_weights(snapshot_id)
        self.assertTrue(resolved['path'].is_file())
        removed = manager.remove_snapshot(job['id'], 'snap1')
        self.assertEqual(removed['id'], 'snap1')
        self.assertFalse((directory / best['file']).is_file())
        self.assertEqual(len(manager.get(job['id'])['snapshots']), 1)
        with self.assertRaises(HTTPException) as missing:
            manager.remove_snapshot(job['id'], 'snap1')
        self.assertEqual(missing.exception.status_code, 404)
        with self.assertRaises(HTTPException) as invalid:
            manager.snapshot(job['id'], 'latest')
        self.assertEqual(invalid.exception.status_code, 400)
        release.set()
        self.wait_terminal(manager, job['id'])
        with self.assertRaises(HTTPException) as finished:
            manager.snapshot(job['id'], 'best')
        self.assertEqual(finished.exception.status_code, 409)

    def test_restart_keeps_last_checkpoint_resumable_and_paused_can_be_cancelled(self):
        def runner(cfg, report, stop):
            report({'epoch': [1], 'train_loss': [0.9], 'test_loss': [0.9], 'train_acc': [60], 'test_acc': [61], 'lr': [0.01]})
        manager = self.manager(runner)
        job = manager.create(self.params, 7, 'fixture')
        self.wait_terminal(manager, job['id'])
        manager.close()
        directory = self.root / job['id']
        state_path = directory / 'state.json'
        state = json.loads(state_path.read_text(encoding='utf-8'))
        state['status'] = 'RUNNING'
        state_path.write_text(json.dumps(state), encoding='utf-8')
        (directory / 'checkpoints').mkdir()
        (directory / 'checkpoints' / 'last.pth').write_bytes(b'fixture-checkpoint')
        recovered = self.manager(lambda *args: None)
        self.assertEqual(recovered.get(job['id'])['status'], 'PAUSED')
        self.assertEqual(recovered.cancel(job['id'])['status'], 'CANCELLED')


if __name__ == '__main__': unittest.main()

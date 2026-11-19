import copy
import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient
from api.main import app
from mnist_lenet.config import load_config

ROOT = Path(__file__).resolve().parents[1]


class TrainingOptionsTests(unittest.TestCase):
    def test_query_options_use_real_yaml_and_registered_capabilities(self):
        with TestClient(app) as client:
            response = client.get('/training/options')
            self.assertEqual(response.status_code, 200, response.text)
            options = response.json()
            self.assertEqual(options['datasets'], client.get('/datasets').json())
            self.assertEqual(options['modelTypes'], client.get('/model-types').json())
        cfg = load_config(ROOT / 'configs/default.yaml')
        dataset = options['datasets'][0]
        self.assertEqual(dataset['datasetId'], 'mnist')
        self.assertEqual(dataset['inputShape'], [1, 28, 28])
        self.assertEqual(dataset['classNames'], [str(i) for i in range(10)])
        self.assertEqual(dataset['supportedSplits'], ['train', 'test'])
        self.assertEqual(dataset['availability'], 'available')
        self.assertIsNone(dataset['datasetVersion'])
        self.assertEqual(dataset['normalization'], {'mean': [0.1387], 'std': [0.3881]})
        self.assertEqual(options['modelTypes'][0]['modelType'], 'lenet')
        self.assertTrue(options['compatibility'][0]['compatible'])
        self.assertTrue(options['onlineTrainingAvailable'])
        self.assertEqual(options['defaults']['epochs'], cfg['training']['epochs'])
        self.assertEqual(options['defaults']['learningRate'], cfg['training']['lr'])
        self.assertEqual(options['optimizers'], ['adam', 'adamw', 'sgd'])
        self.assertEqual(options['schedulers'], ['none', 'step', 'cosine'])

    def test_compatibility_checks_all_dimensions_and_preprocessing(self):
        from mnist_lenet.datasets import dataset_info
        from mnist_lenet.models import model_capabilities, check_compatibility
        dataset = dataset_info('mnist')
        model = model_capabilities()[0]
        for key, value in [('taskType', 'text'), ('inputShape', [3, 28, 28]),
                           ('inputShape', [1, 32, 32]), ('numClasses', 26),
                           ('normalization', {'mean': [0], 'std': [0]}),
                           ('preprocessing', {'colorMode': 'RGB', 'pixelRange': [0, 1]})]:
            with self.subTest(key=key, value=value):
                incompatible = copy.deepcopy(dataset)
                incompatible[key] = value
                result = check_compatibility(incompatible, model)
                self.assertFalse(result['compatible'])
                self.assertTrue(result['reasons'])
        self.assertIn('权重', check_compatibility(dataset, model)['inferenceNote'])

    def test_small_cnn_is_offered_for_available_digit_datasets(self):
        from mnist_lenet.training_config import to_yaml_config

        with TestClient(app) as client:
            response = client.get('/training/options')
            self.assertEqual(response.status_code, 200)
            options = response.json()
        model = next((model for model in options['modelTypes'] if model['modelType'] == 'small_cnn'), None)
        self.assertIsNotNone(model)
        self.assertEqual(model['availability'], 'available')
        datasets = {dataset['datasetId']: dataset for dataset in options['datasets']}
        pairs = {pair['datasetId']: pair['compatible'] for pair in options['compatibility']
                 if pair['modelType'] == 'small_cnn'}
        self.assertTrue(pairs['mnist'])
        self.assertEqual(pairs['emnist_mnist'], datasets['emnist_mnist']['availability'] == 'available')
        for dataset_id in ('mnist', 'emnist_mnist'):
            if pairs[dataset_id]:
                cfg = to_yaml_config({**options['defaults'], 'datasetId': dataset_id,
                                      'modelType': 'small_cnn', 'modelName': 'small-cnn-v1'})
                self.assertEqual(cfg['model']['name'], 'small_cnn')
                self.assertEqual(cfg['model']['num_classes'], 10)
                self.assertEqual(cfg['model']['display_name'], 'small-cnn-v1')
                self.assertEqual(cfg['data']['dataset_id'], dataset_id)
                self.assertEqual([cfg['data']['normalize_mean']], datasets[dataset_id]['normalization']['mean'])

    def test_unified_config_round_trip_and_invalid_values(self):
        from mnist_lenet.training_config import training_options, to_yaml_config, validate_training_config
        defaults = training_options()['defaults']
        cfg = to_yaml_config(defaults)
        self.assertEqual(cfg['data']['dataset_id'], 'mnist')
        self.assertEqual(cfg['model']['name'], 'lenet')
        self.assertEqual(cfg['data']['normalize_std'], 0.3881)
        self.assertEqual(validate_training_config(cfg), defaults)
        for field, value in [('datasetId', 'emnist'), ('modelType', 'cnn'), ('modelName', '../invalid'), ('modelName', 'x' * 65), ('epochs', 0),
                             ('epochs', 1.5), ('batchSize', True), ('batchSize', 0),
                             ('learningRate', float('nan')), ('learningRate', 0),
                             ('optimizer', 'rmsprop'), ('scheduler', 'unknown'),
                             ('seed', -1), ('experimentName', '../escape')]:
            with self.subTest(field=field, value=value), self.assertRaises(ValueError):
                to_yaml_config({**defaults, field: value})

    def test_legacy_config_cli_and_loader_dispatch_remain_supported(self):
        from mnist_lenet.training_config import validate_training_config
        from mnist_lenet.data import build_dataloaders
        from mnist_lenet.datasets import DATASETS
        cfg = load_config(ROOT / 'configs/default.yaml')
        self.assertEqual(validate_training_config(cfg)['datasetId'], 'mnist')
        bad = copy.deepcopy(cfg)
        bad['data']['dataset_id'] = 'unknown'
        with self.assertRaises(ValueError):
            build_dataloaders(bad)
        bad = copy.deepcopy(cfg)
        bad['data']['normalize_std'] = 0.3081
        with self.assertRaises(ValueError):
            validate_training_config(bad)
        with patch.dict(DATASETS['mnist'], {'loader': lambda c: ('train', 'test')}):
            self.assertEqual(build_dataloaders(cfg), ('train', 'test'))
        spec = importlib.util.spec_from_file_location('training_cli', ROOT / 'scripts/train.py')
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        args = module.parse_args(['--set', 'training.epochs=2', '--resume', 'sample.pth'])
        self.assertEqual(args.set, ['training.epochs=2'])
        self.assertEqual(args.resume, 'sample.pth')

    def test_missing_local_dataset_is_unavailable_without_downloading(self):
        from mnist_lenet.datasets import dataset_info
        with patch('mnist_lenet.datasets.Path.is_file', return_value=False):
            self.assertEqual(dataset_info('mnist')['availability'], 'unavailable')

    def test_historical_missing_parameters_remain_null(self):
        from mnist_lenet.training_config import config_values
        values = config_values({'data': {}, 'training': {}, 'model': {}, 'experiment': {}}, legacy_dataset=None)
        self.assertIsNone(values['datasetId'])
        self.assertIsNone(values['seed'])
        self.assertIsNone(values['scheduler'])

    def test_cli_uses_overridden_local_data_path_and_optional_empty_name(self):
        from mnist_lenet.datasets import DATASETS
        from mnist_lenet.training_config import validate_training_config, training_options, to_yaml_config
        cfg = load_config(ROOT / 'configs/default.yaml')
        cfg['data']['cache_dir'] = str(ROOT / 'data/mnist')
        with patch.dict(DATASETS['mnist'], {'default_data': {**DATASETS['mnist']['default_data'], 'cache_dir': './missing-d0-fixture'}}):
            self.assertEqual(validate_training_config(cfg)['datasetId'], 'mnist')
        cfg = to_yaml_config({**training_options()['defaults'], 'experimentName': ''})
        self.assertEqual(cfg['experiment']['name'], 'lenet_mnist')

    def test_corrupt_scheduler_metadata_returns_controlled_503(self):
        import tempfile
        import json
        import yaml
        from api.experiments import ExperimentRepository
        with tempfile.TemporaryDirectory(dir=ROOT / '.runtime/tmp') as path:
            directory = Path(path) / 'lenet_mnist'
            directory.mkdir()
            cfg = load_config(ROOT / 'configs/default.yaml')
            cfg['training']['scheduler'] = 'none'
            (directory / 'config.yaml').write_text(yaml.safe_dump(cfg), encoding='utf-8')
            (directory / 'history.json').write_text(json.dumps({'epoch': []}), encoding='utf-8')
            with TestClient(app) as client, patch('api.main.experiments', ExperimentRepository(Path(path))):
                self.assertEqual(client.get('/experiments/lenet_mnist').status_code, 503)

    def test_registration_entry_can_extend_query_config_and_loader_without_java_constants(self):
        import tempfile
        from mnist_lenet.datasets import DATASETS, dataset_info, register_dataset
        from mnist_lenet.training_config import training_options, to_yaml_config
        from mnist_lenet.data import build_dataloaders
        with tempfile.TemporaryDirectory(dir=ROOT / '.runtime/tmp') as directory, patch.dict(DATASETS):
            # Empty markers test registry availability/dispatch only, not dataset content or training.
            for name in ('train.parquet', 'test.parquet'):
                (Path(directory) / name).touch()
            metadata = {**dataset_info('mnist'), 'datasetId': 'test_digits', 'name': 'Test-only fixture'}
            defaults = {**DATASETS['mnist']['default_data'], 'cache_dir': directory}
            register_dataset(metadata, lambda cfg: ('fixture_train', 'fixture_test'), defaults,
                             {'train': 'train.parquet', 'test': 'test.parquet'})
            cfg = to_yaml_config({**training_options()['defaults'], 'datasetId': 'test_digits'})
            self.assertEqual(build_dataloaders(cfg), ('fixture_train', 'fixture_test'))
            with TestClient(app) as client:
                options = client.get('/training/options').json()
                self.assertIn('test_digits', [d['datasetId'] for d in options['datasets']])
                self.assertTrue(next(p for p in options['compatibility'] if p['datasetId'] == 'test_digits')['compatible'])
            with self.assertRaises(ValueError):
                register_dataset(metadata, lambda cfg: None, defaults, {})

    def test_declared_optimizers_and_schedulers_are_real_trainer_implementations(self):
        import torch
        from mnist_lenet.training_config import training_options, to_yaml_config
        from mnist_lenet.trainer import Trainer
        options = training_options()
        model = torch.nn.Linear(2, 2)
        trainer = Trainer.__new__(Trainer)  # No output directories, training or checkpoint writes.
        for optimizer in options['optimizers']:
            trainer.cfg = to_yaml_config({**options['defaults'], 'optimizer': optimizer})
            self.assertIsInstance(trainer._build_optimizer(model), torch.optim.Optimizer)
        optimizer = trainer._build_optimizer(model)
        for scheduler in options['schedulers']:
            trainer.cfg = to_yaml_config({**options['defaults'], 'scheduler': scheduler})
            result = trainer._build_scheduler(optimizer)
            self.assertEqual(result is None, scheduler == 'none')

    def test_experiment_standard_fields_preserve_original_history(self):
        with TestClient(app) as client:
            detail = client.get('/experiments/lenet_mnist').json()
        self.assertEqual(detail['experimentId'], 'lenet_mnist')
        self.assertEqual(detail['datasetId'], 'mnist')
        self.assertIsNone(detail['datasetVersion'])
        self.assertEqual(detail['modelType'], 'lenet')
        self.assertEqual(detail['trainingConfig']['epochs'], 50)
        self.assertEqual(detail['weightsMetadata'], detail['weights'])
        self.assertEqual(len(detail['metrics']), 50)


if __name__ == '__main__':
    unittest.main()

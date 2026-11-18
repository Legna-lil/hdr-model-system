"""Read-only metadata for explicitly registered local experiments; never load checkpoints."""
import json
import math
from pathlib import Path
import re
from datetime import datetime, timezone

from fastapi import HTTPException
import yaml

from mnist_lenet.config import load_config
from mnist_lenet.training_config import config_values

# Dataset comes from the existing ParquetMNIST training pipeline, not a guessed metric.
EXPERIMENTS = {"lenet_mnist": {"dataset": "MNIST", "datasetId": "mnist", "modelId": "lenet-mnist-001"}}
# Display names for existing models whose IDs are already used in selections and history.
MODEL_DISPLAY_NAMES = {
    "lenet-mnist-001": "lenet-mnist-001",
    "model-train_c8c9a67979084880a6e8d8239818113c": "lenet-mnist-002",
    "model-train_4b8f534603364a22a7d3c59e583b14a3": "lenet-emnist-v1",
}
WEIGHTS = (("best_model.pth", "state_dict", "best"),
           ("final_model.pth", "state_dict", "final"),
           ("checkpoints/best.pth", "training_checkpoint", "checkpoint_best"),
           ("checkpoints/last.pth", "training_checkpoint", "checkpoint_last"))
DELETED_MODEL_MARKER = '.model-deleted'


class ExperimentRepository:
    def __init__(self, runs_root: Path, online_root=None):
        self.root = Path(runs_root).resolve()
        self.online_root = Path(online_root or self.root / 'online').resolve()

    def catalog(self):
        catalog = {key: {**value, 'directory': self.root / key} for key, value in EXPERIMENTS.items()}
        if self.online_root.is_dir():
            for directory in self.online_root.iterdir():
                if not re.fullmatch(r'train_[0-9a-f]{32}', directory.name):
                    continue
                if directory.is_symlink() or not directory.resolve().is_relative_to(self.online_root):
                    raise HTTPException(503, '在线实验目录不合法')
                state_file = directory / 'state.json'
                if not state_file.is_file():
                    continue
                try:
                    state = json.loads(state_file.read_text(encoding='utf-8'))
                    if state['status'] != 'SUCCEEDED':
                        continue
                    catalog[directory.name] = {'directory': directory, 'dataset': state['datasetName'],
                        'datasetId': state['parameters']['datasetId'], 'modelId': 'model-' + directory.name,
                        'trainedAt': state['finishedAt'], 'name': state['name'], 'kind': 'online', 'ownerId': state['ownerId']}
                except (OSError, ValueError, KeyError, TypeError):
                    raise HTTPException(503, '在线实验元信息不可读') from None
        return catalog

    def directory(self, experiment_id):
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]{0,63}", experiment_id):
            raise HTTPException(400, "实验 ID 格式不合法")
        catalog = self.catalog()
        if experiment_id not in catalog:
            raise HTTPException(404, "实验不存在")
        directory = catalog[experiment_id]['directory'].resolve()
        allowed = self.online_root if catalog[experiment_id].get('kind') == 'online' else self.root
        if not directory.is_relative_to(allowed):
            raise HTTPException(503, "实验目录超出允许范围")
        return directory

    def file(self, directory, relative):
        file = (directory / relative).resolve()
        if not file.is_relative_to(directory):
            raise HTTPException(503, "实验文件超出允许范围")
        return file

    def weight_info(self, directory, active_checkpoint=None):
        items = []
        active_path = Path(active_checkpoint).resolve() if active_checkpoint else None
        for relative, weight_type, role in WEIGHTS:
            file = self.file(directory, relative)
            exists = file.is_file()
            stat = file.stat() if exists else None
            items.append({"fileName": Path(relative).name, "path": relative, "type": weight_type,
                          "role": role, "exists": exists, "sizeBytes": stat.st_size if stat else None,
                          "modifiedAt": datetime.fromtimestamp(stat.st_mtime, timezone.utc).isoformat() if stat else None,
                          "active": active_path == file})
        return items

    def detail(self, experiment_id):
        directory = self.directory(experiment_id)
        info = self.catalog()[experiment_id]
        try:
            cfg = load_config(self.file(directory, "config.yaml"))
            history = json.loads(self.file(directory, "history.json").read_text(encoding="utf-8"))
            if not isinstance(cfg, dict) or not isinstance(history, dict):
                raise ValueError("配置或历史结构错误")
            for key in ("training", "data", "model", "experiment"):
                if not isinstance(cfg.get(key, {}), dict):
                    raise ValueError("配置结构错误")
            epochs = history.get("epoch")
            if not isinstance(epochs, list) or any(type(e) is not int or e < 1 for e in epochs):
                raise ValueError("Epoch 列表不合法")
            if any(a >= b for a, b in zip(epochs, epochs[1:])):
                raise ValueError("Epoch 必须递增且不重复")
            columns = {"trainLoss": "train_loss", "trainAccuracy": "train_acc", "testLoss": "test_loss",
                       "testAccuracy": "test_acc", "learningRate": "lr"}
            for field, column in columns.items():
                values = history.get(column)
                if values is None:
                    continue
                if not isinstance(values, list) or len(values) != len(epochs):
                    raise ValueError("指标长度与 Epoch 不一致")
                for value in values:
                    if value is not None and (type(value) not in (int, float) or not math.isfinite(value)
                            or value < 0 or ("Accuracy" in field and value > 100)):
                        raise ValueError("指标包含无效数值")
            metrics = [{"epoch": epoch, **{field: history[column][i] if history.get(column) is not None else None
                        for field, column in columns.items()}} for i, epoch in enumerate(epochs)]
            training, data, model = cfg.get("training", {}), cfg.get("data", {}), cfg.get("model", {})
            configured = training.get("epochs")
            if configured is not None and (type(configured) is not int or configured < 1):
                raise ValueError("配置 Epoch 不合法")
            best = max((m for m in metrics if m["testAccuracy"] is not None),
                       key=lambda m: m["testAccuracy"], default=None)
            parameters = {"dataset": data.get("dataset", info["dataset"]),
                          "model": model.get("name"), "epochs": configured,
                          "batchSize": data.get("batch_size"), "learningRate": training.get("lr")}
            return {"experimentId": experiment_id,
                    "ownerId": info.get('ownerId'),
                    "datasetId": data.get("dataset_id", info.get("datasetId")),
                    "datasetVersion": data.get("dataset_version"), "modelType": model.get("name"),
                    "trainingConfig": config_values(cfg, legacy_dataset=info.get("datasetId")),
                    "weightsMetadata": self.weight_info(directory),
                    "id": experiment_id, "name": info.get('name') or cfg.get("experiment", {}).get("name") or experiment_id,
                    "model": model.get("name"), "dataset": parameters["dataset"], "kind": info.get('kind', 'historical'),
                    "status": "历史实验记录", "configuredEpochs": configured, "epochCount": len(epochs),
                    "progress": min(100, round(len(epochs) / configured * 100)) if configured else None,
                    "bestAccuracy": best["testAccuracy"] if best else None, "bestEpoch": best["epoch"] if best else None,
                    "parameters": parameters, "config": cfg, "metrics": metrics, "epochs": epochs,
                    "loss": [m["testLoss"] for m in metrics], "accuracy": [m["testAccuracy"] for m in metrics],
                    "weights": self.weight_info(directory), "logs": None, "trainedAt": info.get('trainedAt')}
        except (OSError, ValueError, TypeError, yaml.YAMLError) as error:
            raise HTTPException(503, "实验配置或历史文件缺失、损坏或指标不合法") from error

    def list(self):
        rows = []
        for experiment_id in self.catalog():
            detail = self.detail(experiment_id)
            rows.append({key: value for key, value in detail.items()
                         if key not in ("config", "metrics", "epochs", "loss", "accuracy", "weights", "weightsMetadata", "logs")})
        return rows

    def models(self, active_checkpoint=None):
        models = []
        for experiment in self.list():
            directory = self.directory(experiment["id"])
            if (directory / DELETED_MODEL_MARKER).exists():
                continue
            weights = self.weight_info(directory, active_checkpoint)
            model_id = self.catalog()[experiment["id"]]["modelId"]
            name = MODEL_DISPLAY_NAMES.get(model_id) or experiment["trainingConfig"].get("modelName") or experiment["model"]
            models.append({"id": model_id,
                           "ownerId": experiment.get('ownerId'), "datasetId": experiment["datasetId"],
                           "name": name, "architecture": experiment["model"],
                           "version": None, "trainedAt": experiment['trainedAt'], "accuracy": experiment["bestAccuracy"],
                           "bestEpoch": experiment["bestEpoch"], "experimentId": experiment["id"],
                           "weightType": "state_dict", "metricSource": "history.json:test_acc",
                           "active": any(weight["active"] for weight in weights), "weights": weights})
        return models

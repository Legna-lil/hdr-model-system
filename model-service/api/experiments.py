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
from mnist_lenet.uploaded_datasets import CROSS_VALIDATION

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
SNAPSHOT_MODEL_ID = re.compile(r"model-(train_[0-9a-f]{32})-(snap\d+)")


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
                        'validationStrategy': state['parameters'].get('validationStrategy'),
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
        snapshots = (directory / "snapshots")
        if snapshots.is_dir():
            for file in sorted(snapshots.glob("*.pth"), reverse=True):
                relative = f"snapshots/{file.name}"
                stat = file.stat()
                items.append({"fileName": file.name, "path": relative, "type": "PyTorch state_dict",
                              "role": "snapshot", "exists": True, "sizeBytes": stat.st_size,
                              "modifiedAt": datetime.fromtimestamp(stat.st_mtime, timezone.utc).isoformat(),
                              "active": active_path == file.resolve()})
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

    def model_weights(self, model_id):
        """Resolve a registered model to the state dict that should seed a new run.

        Preference: best weights, then final weights, then the best training
        checkpoint. Snapshot models resolve to their stored snapshot. Returns
        None when the model has no readable weights.
        """
        # Registered ids include historical ids such as `lenet-mnist-001` and
        # online ids such as `model-train_<uuid>`; the catalog decides existence.
        if not isinstance(model_id, str) or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]{0,74}", model_id):
            raise HTTPException(400, "基础模型 ID 格式不合法")
        for model in self.models():
            if model["id"] != model_id:
                continue
            if model.get("snapshot"):
                weight = model["weights"][0]
                if not weight["exists"]:
                    return None
                directory = (self.online_root / model["experimentId"]).resolve()
                file = (directory / weight["path"]).resolve()
                if not file.is_relative_to(directory) or not file.is_file():
                    return None
                return {"modelId": model_id, "name": model["name"],
                        "architecture": model["architecture"], "datasetId": model["datasetId"],
                        "experimentId": model["experimentId"], "relative": weight["path"], "path": file}
            directory = self.directory(model["experimentId"])
            for role in ("best", "final", "checkpoint_best"):
                weight = next((item for item in model["weights"]
                               if item["role"] == role and item["exists"]), None)
                if weight:
                    return {"modelId": model_id, "name": model["name"],
                            "architecture": model["architecture"], "datasetId": model["datasetId"],
                            "experimentId": model["experimentId"], "relative": weight["path"],
                            "path": self.file(directory, weight["path"])}
            return None
        return None

    def snapshot_model(self, model_id):
        """Resolve `model-train_<uuid>-snapN` to its stored snapshot, if any."""
        match = SNAPSHOT_MODEL_ID.fullmatch(model_id) if isinstance(model_id, str) else None
        if not match:
            return None
        job_id, snap_id = match.groups()
        directory = (self.online_root / job_id).resolve()
        if not directory.is_relative_to(self.online_root):
            raise HTTPException(503, "快照目录超出允许范围")
        state_file = directory / "state.json"
        if not state_file.is_file():
            return None
        try:
            state = json.loads(state_file.read_text(encoding="utf-8"))
            entry = next((item for item in state.get("snapshots") or []
                          if isinstance(item, dict) and item.get("id") == snap_id), None)
        except (OSError, ValueError, AttributeError):
            return None
        if not entry:
            return None
        file = (directory / str(entry.get("file") or "")).resolve()
        if not file.is_relative_to(directory) or not file.is_file():
            return None
        config = directory / "config.yaml"
        return {"modelId": model_id, "experimentId": job_id, "snapshot": entry,
                "state": state, "path": file, "relative": entry.get("file"),
                "config": config if config.is_file() else None}

    def snapshot_models(self, active_checkpoint=None):
        """Snapshots are first-class models: usable for inference and fine-tuning."""
        models = []
        if not self.online_root.is_dir():
            return models
        active_path = Path(active_checkpoint).resolve() if active_checkpoint else None
        for directory in sorted(self.online_root.iterdir()):
            if not re.fullmatch(r"train_[0-9a-f]{32}", directory.name):
                continue
            state_file = directory / "state.json"
            if not state_file.is_file():
                continue
            try:
                state = json.loads(state_file.read_text(encoding="utf-8"))
            except (OSError, ValueError):
                continue
            if not isinstance(state, dict):
                continue
            for snapshot in state.get("snapshots") or []:
                if not isinstance(snapshot, dict) or not re.fullmatch(r"snap\d+", str(snapshot.get("id"))):
                    continue
                relative = str(snapshot.get("file") or "")
                file = (directory / relative).resolve()
                if not file.is_relative_to(directory.resolve()) or not file.is_file():
                    continue
                config = state.get("config") if isinstance(state.get("config"), dict) else {}
                model_config = config.get("model") if isinstance(config.get("model"), dict) else {}
                parameters = state.get("parameters") if isinstance(state.get("parameters"), dict) else {}
                base = (model_config.get("display_name") or parameters.get("modelName")
                        or state.get("name") or directory.name)
                source = snapshot.get("source")
                epoch = snapshot.get("epoch")
                label = f"{base} · 快照 E{epoch} {'最佳' if source == 'best' else '当前'}"
                model_id = f"model-{directory.name}-{snapshot.get('id')}"
                stat = file.stat()
                models.append({
                    "id": model_id, "ownerId": state.get("ownerId"), "datasetId": parameters.get("datasetId"),
                    "name": label, "architecture": model_config.get("name"), "version": None,
                    "trainedAt": snapshot.get("createdAt"), "accuracy": snapshot.get("accuracy"),
                    "bestEpoch": epoch, "experimentId": directory.name,
                    "weightType": "state_dict", "metricSource": "snapshot",
                    "defaultWeight": relative, "snapshot": True, "snapshotSource": source, "jobId": directory.name,
                    "active": bool(active_path and active_path == file),
                    "weights": [{"fileName": file.name, "path": relative, "type": "PyTorch state_dict",
                                 "role": "snapshot", "exists": True, "sizeBytes": stat.st_size,
                                 "modifiedAt": datetime.fromtimestamp(stat.st_mtime, timezone.utc).isoformat(),
                                 "active": bool(active_path and active_path == file)}]})
        return models

    def models(self, active_checkpoint=None):
        models = []
        for identifier, info in self.catalog().items():
            experiment = self.detail(identifier)
            directory = self.directory(identifier)
            if (directory / DELETED_MODEL_MARKER).exists():
                continue
            weights = self.weight_info(directory, active_checkpoint)
            model_id = info["modelId"]
            name = MODEL_DISPLAY_NAMES.get(model_id) or experiment["trainingConfig"].get("modelName") or experiment["model"]
            cross_validation = experiment["trainingConfig"].get("validationStrategy") == CROSS_VALIDATION
            metrics = experiment["metrics"] if cross_validation else []
            final_metric = metrics[-1] if metrics else None
            models.append({"id": model_id,
                           "ownerId": experiment.get('ownerId'), "datasetId": experiment["datasetId"],
                           "name": name, "architecture": experiment["model"],
                           "version": None, "trainedAt": experiment['trainedAt'],
                           "accuracy": final_metric["testAccuracy"] if final_metric else experiment["bestAccuracy"],
                           "bestEpoch": final_metric["epoch"] if final_metric else experiment["bestEpoch"], "experimentId": experiment["id"],
                           "weightType": "state_dict",
                           "metricSource": "cross_validation_5:last_epoch" if cross_validation else "history.json:test_acc",
                           "defaultWeight": "final_model.pth" if cross_validation else "best_model.pth", "snapshot": False, "snapshotSource": None, "jobId": None,
                           "active": any(weight["active"] for weight in weights), "weights": weights})
        models.extend(self.snapshot_models(active_checkpoint))
        return models

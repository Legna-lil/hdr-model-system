"""One training contract for queries, validation and legacy YAML/CLI adaptation."""
import copy
import math
import re

from .config import load_config
from .datasets import DEFAULT_CONFIG, dataset_catalog, dataset_entry, dataset_info
from .uploaded_datasets import HOLDOUT_DEFAULT, VALIDATION_STRATEGIES
from .models import model_capabilities, check_compatibility

OPTIMIZERS = ("adam", "adamw", "sgd")
SCHEDULERS = ("none", "step", "cosine")
# D0 input policy; optimizer/scheduler algorithms remain in the existing Trainer.
CONSTRAINTS = {"epochs": {"type": "integer", "min": 1, "max": 1000},
               "batchSize": {"type": "integer", "min": 1, "max": 4096},
               "learningRate": {"type": "number", "min": 0.000001, "max": 1},
               "seed": {"type": "integer", "min": 0, "max": 4294967295},
               "experimentName": {"type": "string", "maxLength": 64, "pattern": "^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$"},
               "modelName": {"type": "string", "maxLength": 64, "pattern": "^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$"}}


def config_values(cfg: dict, *, legacy_dataset="mnist"):
    data, training = cfg.get("data", {}), cfg.get("training", {})
    scheduler = training.get("scheduler")
    if scheduler is not None and not isinstance(scheduler, dict):
        raise ValueError("scheduler 必须为包含 type 的配置对象")
    return {"datasetId": data.get("dataset_id", legacy_dataset), "modelType": cfg.get("model", {}).get("name"),
            "epochs": training.get("epochs"), "batchSize": data.get("batch_size"),
            "learningRate": training.get("lr"), "optimizer": training.get("optimizer"),
            "scheduler": (training.get("scheduler") or {}).get("type"),
            "seed": cfg.get("experiment", {}).get("seed"),
            "experimentName": cfg.get("experiment", {}).get("name"),
            "modelName": cfg.get("model", {}).get("display_name"),
            "validationStrategy": data.get("validation_strategy")}


def validate_options(values: dict, *, cache_dir=None, owner_id=None):
    values = dict(values)
    for field in ("experimentName", "modelName"):
        if values.get(field) == "":
            values[field] = None
    for field, constraint in CONSTRAINTS.items():
        value = values.get(field)
        if constraint["type"] == "string":
            if value is not None and (not isinstance(value, str) or not re.fullmatch(constraint["pattern"], value)):
                raise ValueError(f"{field} 仅允许 1–64 位字母、数字、下划线和连字符，以字母或数字开头")
            continue
        correct_type = type(value) is int if constraint["type"] == "integer" else type(value) in (int, float)
        if not correct_type or not constraint["min"] <= value <= constraint["max"] or not math.isfinite(value):
            raise ValueError(f"{field} 必须为 {constraint['min']}–{constraint['max']} 的 {constraint['type']}")
    if values.get("optimizer") not in OPTIMIZERS:
        raise ValueError("不支持的 optimizer")
    if values.get("scheduler") not in SCHEDULERS:
        raise ValueError("不支持的 scheduler")
    dataset = dataset_info(values.get("datasetId"), cache_dir=cache_dir, owner_id=owner_id)
    strategy = values.get("validationStrategy")
    if dataset.get("source") == "upload":
        if strategy is None:
            values["validationStrategy"] = HOLDOUT_DEFAULT
        elif strategy not in VALIDATION_STRATEGIES:
            raise ValueError("不支持的 validationStrategy")
    elif strategy is not None:
        raise ValueError("内置数据集使用固定划分，不支持 validationStrategy")
    model = next((m for m in model_capabilities() if m["modelType"] == values.get("modelType")), None)
    if model is None:
        raise ValueError("未注册的模型架构")
    compatible = check_compatibility(dataset, model)
    if not compatible["compatible"]:
        raise ValueError("不支持的训练组合: " + "、".join(compatible["reasons"]))
    return values


def validate_training_config(cfg: dict):
    values = config_values(cfg)
    # Preserve original CLI fallbacks; history readers do not invent these values.
    if values["seed"] is None:
        values["seed"] = 42
    if values["scheduler"] is None:
        values["scheduler"] = "none"
    elif isinstance(values["scheduler"], str):
        values["scheduler"] = values["scheduler"].lower()
    if isinstance(values["optimizer"], str):
        values["optimizer"] = values["optimizer"].lower()
    values = validate_options(values, cache_dir=cfg["data"].get("cache_dir"))
    info = dataset_info(values["datasetId"])
    data, model = cfg["data"], cfg["model"]
    if ([data.get("normalize_mean")] != info["normalization"]["mean"]
            or [data.get("normalize_std")] != info["normalization"]["std"]):
        raise ValueError("YAML 归一化参数与数据集注册不一致")
    if model.get("num_classes") != info["numClasses"]:
        raise ValueError("YAML 类别数量与数据集注册不一致")
    return values


def to_yaml_config(values: dict, base: dict | None = None, *, owner_id=None):
    values = validate_options(copy.deepcopy(values), owner_id=owner_id)
    cfg = copy.deepcopy(base) if base is not None else load_config(DEFAULT_CONFIG)
    entry = dataset_entry(values["datasetId"], owner_id)
    cfg["data"] = {**entry["default_data"], "dataset_id": values["datasetId"], "batch_size": values["batchSize"]}
    if values.get("validationStrategy") is not None:
        cfg["data"]["validation_strategy"] = values["validationStrategy"]
    cfg["model"].update(name=values["modelType"], num_classes=entry["metadata"]["numClasses"])
    cfg["model"].pop("display_name", None)
    if values.get("modelName") is not None:
        cfg["model"]["display_name"] = values["modelName"]
    cfg["training"].update(epochs=values["epochs"], lr=values["learningRate"], optimizer=values["optimizer"])
    cfg["training"]["scheduler"] = {"type": values["scheduler"]}
    cfg["experiment"]["seed"] = values["seed"]
    if values.get("experimentName") is not None:
        cfg["experiment"]["name"] = values["experimentName"]
    validate_training_config(cfg)
    return cfg


def training_options(owner_id=None):
    datasets, models = dataset_catalog(owner_id), model_capabilities()
    return {"datasets": datasets, "modelTypes": models,
            "compatibility": [check_compatibility(d, m) for d in datasets for m in models],
            "defaults": config_values(load_config(DEFAULT_CONFIG)), "constraints": copy.deepcopy(CONSTRAINTS),
            "optimizers": list(OPTIMIZERS), "schedulers": list(SCHEDULERS), "onlineTrainingAvailable": True}

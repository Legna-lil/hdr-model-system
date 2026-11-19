from __future__ import annotations

from typing import Callable
import copy
import math

import torch.nn as nn
import torch.nn.functional as F

ModelBuilder = Callable[..., nn.Module]
_REGISTRY: dict[str, ModelBuilder] = {}
_CAPABILITIES: dict[str, dict] = {}


def register_model(name: str, *, capabilities: dict | None = None):
    def deco(fn: ModelBuilder) -> ModelBuilder:
        _REGISTRY[name] = fn
        if capabilities is not None:
            _CAPABILITIES[name] = {**copy.deepcopy(capabilities), "modelType": name}
        return fn
    return deco


def build_model(name: str, **kwargs) -> nn.Module:
    if name not in _REGISTRY:
        raise KeyError(f"unknown model '{name}', available: {sorted(_REGISTRY)}")
    return _REGISTRY[name](**kwargs)


def model_capabilities():
    return [{**copy.deepcopy(info), "availability": "available" if name in _REGISTRY else "unavailable"}
            for name, info in _CAPABILITIES.items()]


def check_compatibility(dataset: dict, model: dict):
    reasons = []
    if dataset["taskType"] not in model["supportedTaskTypes"]:
        reasons.append("任务类型不匹配")
    if dataset["inputShape"][0] != model["inputChannels"]:
        reasons.append("输入通道数不匹配")
    if dataset["inputShape"][1:] != model["inputSize"]:
        reasons.append("输入尺寸不匹配")
    if dataset["numClasses"] != model["numClasses"]:
        reasons.append("类别数量不匹配")
    preprocessing = dataset.get("preprocessing", {})
    if any(preprocessing.get(k) != v for k, v in model["requiredPreprocessing"].items()):
        reasons.append("预处理条件不匹配")
    norm = dataset.get("normalization", {})
    mean, std = norm.get("mean", []), norm.get("std", [])
    if (len(mean) != model["inputChannels"] or len(std) != model["inputChannels"]
            or any(type(v) not in (int, float) or not math.isfinite(v) for v in mean + std)
            or any(v <= 0 for v in std)):
        reasons.append("归一化配置不合法")
    if dataset.get("availability") != "available" or model.get("availability") != "available":
        reasons.append("数据或模型当前不可用")
    return {"datasetId": dataset["datasetId"], "modelType": model["modelType"],
            "compatible": not reasons, "reasons": reasons,
            "inferenceNote": "仅表示架构可训练；已有权重仅对其训练数据集及原预处理经过验证，跨数据集必须重新评估。"}


@register_model("lenet", capabilities={
    "name": "LeNet", "description": "现有 28×28 灰度十类 LeNet 网络",
    "inputChannels": 1, "inputSize": [28, 28], "numClasses": 10,
    "supportedTaskTypes": ["digit_classification"],
    "requiredPreprocessing": {"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"}})
class LeNet(nn.Module):
    """LeNet-5 适配 28x28 输入，C5 用 kernel=4。"""

    def __init__(self, num_classes: int = 10, dropout: float = 0.3):
        super().__init__()
        self.conv1 = nn.Conv2d(1, 6, 5)     # 28 -> 24
        self.pool1 = nn.MaxPool2d(2, 2)     # 24 -> 12
        self.conv2 = nn.Conv2d(6, 16, 5)    # 12 -> 8
        self.pool2 = nn.MaxPool2d(2, 2)     # 8  -> 4
        self.conv3 = nn.Conv2d(16, 120, 4)  # 4  -> 1
        self.fc1 = nn.Linear(120, 84)
        self.fc2 = nn.Linear(84, num_classes)
        self.dropout = nn.Dropout(dropout)

    def forward(self, x):
        x = F.relu(self.conv1(x))
        x = self.pool1(x)
        x = F.relu(self.conv2(x))
        x = self.pool2(x)
        x = F.relu(self.conv3(x))
        x = x.flatten(1)
        x = F.relu(self.fc1(x))
        x = self.dropout(x)
        return self.fc2(x)


@register_model("small_cnn", capabilities={
    "name": "Small CNN", "description": "三层卷积的 28×28 灰度十类网络",
    "inputChannels": 1, "inputSize": [28, 28], "numClasses": 10,
    "supportedTaskTypes": ["digit_classification"],
    "requiredPreprocessing": {"colorMode": "L", "pixelRange": [0, 1], "foreground": "bright"}})
class SmallCNN(nn.Module):
    def __init__(self, num_classes: int = 10, dropout: float = 0.3):
        super().__init__()
        self.features = nn.Sequential(
            nn.Conv2d(1, 16, kernel_size=3, padding=1),
            nn.ReLU(),
            nn.MaxPool2d(2),
            nn.Conv2d(16, 32, kernel_size=3, padding=1),
            nn.ReLU(),
            nn.MaxPool2d(2),
            nn.Conv2d(32, 64, kernel_size=3, padding=1),
            nn.ReLU(),
        )
        self.classifier = nn.Sequential(
            nn.Flatten(),
            nn.Dropout(dropout),
            nn.Linear(64 * 7 * 7, num_classes),
        )

    def forward(self, x):
        return self.classifier(self.features(x))

from __future__ import annotations

from typing import Callable

import torch.nn as nn
import torch.nn.functional as F

ModelBuilder = Callable[..., nn.Module]
_REGISTRY: dict[str, ModelBuilder] = {}


def register_model(name: str):
    def deco(fn: ModelBuilder) -> ModelBuilder:
        _REGISTRY[name] = fn
        return fn
    return deco


def build_model(name: str, **kwargs) -> nn.Module:
    if name not in _REGISTRY:
        raise KeyError(f"unknown model '{name}', available: {sorted(_REGISTRY)}")
    return _REGISTRY[name](**kwargs)


@register_model("lenet")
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
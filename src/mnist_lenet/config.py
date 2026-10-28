from __future__ import annotations

import copy
from pathlib import Path

import yaml


def deep_merge(base: dict, override: dict) -> dict:
    """递归合并 override 到 base 的深拷贝上。"""
    result = copy.deepcopy(base)
    for k, v in override.items():
        if isinstance(v, dict) and isinstance(result.get(k), dict):
            result[k] = deep_merge(result[k], v)
        else:
            result[k] = copy.deepcopy(v)
    return result


def load_config(path: str | Path, overrides: dict | None = None) -> dict:
    with Path(path).open("r", encoding="utf-8") as f:
        cfg = yaml.safe_load(f) or {}
    if overrides:
        cfg = deep_merge(cfg, overrides)
    return cfg


def parse_override(s: str) -> dict:
    """'training.lr=0.0005' -> {'training': {'lr': 0.0005}}"""
    if "=" not in s:
        raise ValueError(f"--set expects key=value, got: {s}")
    key, raw = s.split("=", 1)
    try:
        value = yaml.safe_load(raw)
    except yaml.YAMLError:
        value = raw

    parts = key.split(".")
    root: dict = {}
    cur = root
    for p in parts[:-1]:
        cur[p] = {}
        cur = cur[p]
    cur[parts[-1]] = value
    return root
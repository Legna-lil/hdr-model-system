from __future__ import annotations

import numpy as np


def confusion_matrix(y_true: np.ndarray, y_pred: np.ndarray, num_classes: int = 10) -> np.ndarray:
    cm = np.zeros((num_classes, num_classes), dtype=np.int64)
    for t, p in zip(y_true.astype(int), y_pred.astype(int)):
        cm[t, p] += 1
    return cm


def per_class_accuracy(cm: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    return np.diag(cm), cm.sum(axis=1)


def overall_accuracy(cm: np.ndarray) -> float:
    total = int(cm.sum())
    return float(np.trace(cm) / total) if total else 0.0
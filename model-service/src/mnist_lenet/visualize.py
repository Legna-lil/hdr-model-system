from __future__ import annotations

from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import torch


def save_training_curves(history: dict, save_path: str | Path):
    save_path = Path(save_path)
    save_path.parent.mkdir(parents=True, exist_ok=True)

    epochs = history["epoch"]
    fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(12, 4))
    ax1.plot(epochs, history["train_loss"], "b-", label="Train")
    ax1.plot(epochs, history["test_loss"],  "r-", label="Test")
    ax1.set(xlabel="Epoch", ylabel="Loss", title="Loss")
    ax1.grid(alpha=0.3); ax1.legend()

    ax2.plot(epochs, history["train_acc"], "b-", label="Train")
    ax2.plot(epochs, history["test_acc"],  "r-", label="Test")
    ax2.set(xlabel="Epoch", ylabel="Accuracy (%)", title="Accuracy")
    ax2.grid(alpha=0.3); ax2.legend()

    fig.tight_layout()
    fig.savefig(save_path, dpi=120)
    plt.close(fig)


def save_confusion_matrix(cm: np.ndarray, save_path: str | Path):
    save_path = Path(save_path)
    save_path.parent.mkdir(parents=True, exist_ok=True)

    n = cm.shape[0]
    fig, ax = plt.subplots(figsize=(8, 7))
    im = ax.imshow(cm, cmap="Blues")
    ax.set_xticks(range(n)); ax.set_yticks(range(n))
    ax.set(xlabel="Predicted", ylabel="True", title="Confusion Matrix")

    vmax = cm.max() if cm.size else 0
    for i in range(n):
        for j in range(n):
            v = cm[i, j]
            color = "white" if vmax and v > vmax / 2 else "black"
            ax.text(j, i, str(v), ha="center", va="center",
                    color=color, fontsize=8)
    fig.colorbar(im, ax=ax)
    fig.tight_layout()
    fig.savefig(save_path, dpi=120)
    plt.close(fig)


def save_sample_predictions(images: torch.Tensor, labels: torch.Tensor,
                            preds: torch.Tensor, save_path: str | Path,
                            mean: float = 0.1387, std: float = 0.3881,
                            n: int = 16):
    save_path = Path(save_path)
    save_path.parent.mkdir(parents=True, exist_ok=True)

    n = min(n, len(images))
    fig, axes = plt.subplots(4, 4, figsize=(8, 8))
    for i, ax in enumerate(axes.flat):
        if i >= n:
            ax.axis("off"); continue
        img = images[i].squeeze().numpy() * std + mean     # 反归一化
        ax.imshow(img, cmap="gray")
        t, p = int(labels[i]), int(preds[i])
        ax.set_title(f"T:{t}  P:{p}", color="green" if t == p else "red", fontsize=10)
        ax.axis("off")
    fig.tight_layout()
    fig.savefig(save_path, dpi=120)
    plt.close(fig)
from __future__ import annotations

import csv
import json
import time
from pathlib import Path

import torch
import torch.nn as nn
import yaml
from tqdm import tqdm

from . import visualize
from .utils import resolve_device, setup_logger


class TrainingCancelled(Exception):
    """Cooperative cancellation checked between batches."""


def check_cancelled(stop_requested):
    if stop_requested and stop_requested():
        raise TrainingCancelled()


@torch.no_grad()
def evaluate_model(model, loader, criterion, device, return_preds: bool = False, stop_requested=None):
    model.eval()
    total = correct = 0
    running = 0.0
    preds_all, labels_all = [], []
    for images, labels in loader:
        check_cancelled(stop_requested)
        images, labels = images.to(device), labels.to(device)
        outputs = model(images)
        running += criterion(outputs, labels).item() * images.size(0)
        p = outputs.argmax(dim=1)
        correct += (p == labels).sum().item()
        total += labels.size(0)
        if return_preds:
            preds_all.append(p.cpu()); labels_all.append(labels.cpu())

    loss = running / total
    acc = 100.0 * correct / total
    if return_preds:
        return loss, acc, torch.cat(preds_all), torch.cat(labels_all)
    return loss, acc


class Trainer:
    def __init__(self, cfg: dict):
        self.cfg = cfg
        self.device = resolve_device(cfg.get("device", "auto"))

        exp_name = cfg["experiment"]["name"]
        out_root = Path(cfg["experiment"]["output_dir"])
        self.out_dir  = out_root / exp_name
        self.ckpt_dir = self.out_dir / "checkpoints"
        self.log_dir  = self.out_dir / "logs"
        self.fig_dir  = self.out_dir / "figures"
        for d in (self.ckpt_dir, self.log_dir, self.fig_dir):
            d.mkdir(parents=True, exist_ok=True)

        with (self.out_dir / "config.yaml").open("w", encoding="utf-8") as f:
            yaml.safe_dump(cfg, f, allow_unicode=True)

        self.logger = setup_logger("trainer", self.log_dir / "train.log")
        self.logger.info(f"output_dir = {self.out_dir.resolve()}")
        self.logger.info(f"device     = {self.device}")

    # ---------- optimizer / scheduler ----------
    def _build_optimizer(self, model):
        t = self.cfg["training"]
        name = t["optimizer"].lower()
        common = dict(lr=t["lr"], weight_decay=t.get("weight_decay", 0.0))
        if name == "adam":
            return torch.optim.Adam(model.parameters(), **common)
        if name == "adamw":
            return torch.optim.AdamW(model.parameters(), **common)
        if name == "sgd":
            return torch.optim.SGD(model.parameters(),
                                   momentum=t.get("momentum", 0.9), **common)
        raise ValueError(f"unknown optimizer: {name}")

    def _build_scheduler(self, optimizer):
        s = self.cfg["training"].get("scheduler") or {}
        t = (s.get("type") or "none").lower()
        if t == "none":
            return None
        if t == "step":
            return torch.optim.lr_scheduler.StepLR(
                optimizer, step_size=s.get("step_size", 3), gamma=s.get("gamma", 0.1))
        if t == "cosine":
            return torch.optim.lr_scheduler.CosineAnnealingLR(
                optimizer, T_max=self.cfg["training"]["epochs"])
        raise ValueError(f"unknown scheduler: {t}")

    # ---------- training ----------
    def fit(self, model, train_loader, test_loader,
            criterion: nn.Module | None = None,
            resume_from: str | Path | None = None, on_epoch=None, stop_requested=None):
        model = model.to(self.device)
        criterion = criterion or nn.CrossEntropyLoss()
        optimizer = self._build_optimizer(model)
        scheduler = self._build_scheduler(optimizer)

        start_epoch = 1
        best_acc = 0.0
        history = {"epoch": [], "train_loss": [], "train_acc": [],
                   "test_loss": [], "test_acc": [], "lr": []}

        if resume_from:
            state = torch.load(resume_from, map_location=self.device)
            model.load_state_dict(state["model"])
            optimizer.load_state_dict(state["optimizer"])
            if scheduler and state.get("scheduler"):
                scheduler.load_state_dict(state["scheduler"])
            start_epoch = state["epoch"] + 1
            best_acc = state.get("best_acc", 0.0)
            history = state.get("history", history)
            self.logger.info(f"resume from {resume_from} @ epoch {start_epoch - 1}")

        epochs = self.cfg["training"]["epochs"]
        for epoch in range(start_epoch, epochs + 1):
            check_cancelled(stop_requested)
            t0 = time.time()
            train_loss, train_acc = self._train_one_epoch(
                model, train_loader, criterion, optimizer, stop_requested)
            test_loss, test_acc = evaluate_model(
                model, test_loader, criterion, self.device, stop_requested=stop_requested)

            if scheduler:
                scheduler.step()
            lr_now = optimizer.param_groups[0]["lr"]

            for k, v in zip(
                ("epoch", "train_loss", "train_acc", "test_loss", "test_acc", "lr"),
                (epoch, train_loss, train_acc, test_loss, test_acc, lr_now),
            ):
                history[k].append(v)

            self.logger.info(
                f"Epoch [{epoch:2d}/{epochs}] "
                f"train_loss={train_loss:.4f} acc={train_acc:.2f}% | "
                f"test_loss={test_loss:.4f} acc={test_acc:.2f}% | "
                f"lr={lr_now:.2e} ({time.time()-t0:.1f}s)")

            self._save_ckpt(self.ckpt_dir / "last.pth",
                            model, optimizer, scheduler, epoch, best_acc, history)

            if test_acc > best_acc:
                best_acc = test_acc
                self._save_ckpt(self.ckpt_dir / "best.pth",
                                model, optimizer, scheduler, epoch, best_acc, history)
                torch.save(model.state_dict(), self.out_dir / "best_model.pth")
                self.logger.info(f"  ↳ new best ({best_acc:.2f}%) saved")

            if on_epoch:
                self._save_history(history)
                on_epoch(history)

        check_cancelled(stop_requested)
        torch.save(model.state_dict(), self.out_dir / "final_model.pth")
        self._save_history(history)
        visualize.save_training_curves(history, self.fig_dir / "curves.png")
        self.logger.info(f"done. best test acc = {best_acc:.2f}%")
        return model, history

    def _train_one_epoch(self, model, loader, criterion, optimizer, stop_requested=None):
        model.train()
        total = correct = 0
        running = 0.0
        pbar = tqdm(loader, desc="train", leave=False)
        for images, labels in pbar:
            check_cancelled(stop_requested)
            images, labels = images.to(self.device), labels.to(self.device)
            outputs = model(images)
            loss = criterion(outputs, labels)

            optimizer.zero_grad()
            loss.backward()
            optimizer.step()

            running += loss.item() * images.size(0)
            correct += (outputs.argmax(1) == labels).sum().item()
            total += labels.size(0)
            pbar.set_postfix(loss=f"{running/total:.4f}",
                             acc=f"{100*correct/total:.2f}%")
        return running / total, 100.0 * correct / total

    # ---------- misc ----------
    @staticmethod
    def _save_ckpt(path: Path, model, optimizer, scheduler, epoch, best_acc, history):
        torch.save({
            "model": model.state_dict(),
            "optimizer": optimizer.state_dict(),
            "scheduler": scheduler.state_dict() if scheduler else None,
            "epoch": epoch,
            "best_acc": best_acc,
            "history": history,
        }, str(path))

    def _save_history(self, history: dict):
        with (self.out_dir / "history.json").open("w", encoding="utf-8") as f:
            json.dump(history, f, indent=2)
        keys = ["epoch", "train_loss", "train_acc", "test_loss", "test_acc", "lr"]
        with (self.out_dir / "history.csv").open("w", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            w.writerow(keys)
            for i in range(len(history["epoch"])):
                w.writerow([history[k][i] for k in keys])

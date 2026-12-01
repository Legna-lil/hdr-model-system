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


class TrainingPaused(Exception):
    """Cooperative pause; raised between epochs after the last checkpoint is saved."""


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
            resume_from: str | Path | None = None, on_epoch=None, stop_requested=None,
            pause_requested=None, *, save_weights=True):
        model = model.to(self.device)
        criterion = criterion or nn.CrossEntropyLoss()
        optimizer = self._build_optimizer(model)
        scheduler = self._build_scheduler(optimizer)

        start_epoch = 1
        start_batch = 0
        partial = None
        best_acc = 0.0
        history = {"epoch": [], "train_loss": [], "train_acc": [],
                   "test_loss": [], "test_acc": [], "lr": []}

        if resume_from:
            state = torch.load(resume_from, map_location=self.device)
            model.load_state_dict(state["model"])
            optimizer.load_state_dict(state["optimizer"])
            if scheduler and state.get("scheduler"):
                scheduler.load_state_dict(state["scheduler"])
            best_acc = state.get("best_acc", 0.0)
            history = state.get("history", history)
            if "batch" in state:
                # Mid-epoch pause: continue the same epoch from this batch.
                start_epoch = state["epoch"]
                start_batch = state["batch"]
                partial = state.get("partial")
                self.logger.info(f"resume from {resume_from} @ epoch {start_epoch} batch {start_batch}")
            else:
                start_epoch = state["epoch"] + 1
                self.logger.info(f"resume from {resume_from} @ epoch {start_epoch - 1}")

        epochs = self.cfg["training"]["epochs"]
        for epoch in range(start_epoch, epochs + 1):
            check_cancelled(stop_requested)
            # Deterministic shuffle per epoch, so a paused epoch can be skipped
            # back to the exact batch where it stopped.
            seed = int(self.cfg["experiment"]["seed"]) + epoch
            sampler = getattr(train_loader, "sampler", None)
            if sampler is not None and hasattr(sampler, "generator"):
                sampler.generator = torch.Generator().manual_seed(seed)
            elif hasattr(train_loader, "generator"):
                train_loader.generator = torch.Generator().manual_seed(seed)
            t0 = time.time()
            pause_state = {}
            try:
                train_loss, train_acc = self._train_one_epoch(
                    model, train_loader, criterion, optimizer, stop_requested, pause_requested,
                    start_batch=start_batch if epoch == start_epoch else 0,
                    partial=partial if epoch == start_epoch else None,
                    pause_state=pause_state)
            except TrainingPaused:
                self._save_pause_ckpt(model, optimizer, scheduler, epoch, best_acc, history, pause_state)
                raise
            test_loss, test_acc = (None, None)
            if test_loader is not None:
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

            validation = f" | test_loss={test_loss:.4f} acc={test_acc:.2f}%" if test_acc is not None else ""
            self.logger.info(f"Epoch [{epoch:2d}/{epochs}] train_loss={train_loss:.4f} "
                             f"acc={train_acc:.2f}%{validation} | lr={lr_now:.2e} ({time.time()-t0:.1f}s)")

            if save_weights:
                self._save_ckpt(self.ckpt_dir / "last.pth",
                                model, optimizer, scheduler, epoch, best_acc, history)

            if test_acc is not None and test_acc > best_acc:
                best_acc = test_acc
                if save_weights:
                    self._save_ckpt(self.ckpt_dir / "best.pth",
                                    model, optimizer, scheduler, epoch, best_acc, history)
                    torch.save(model.state_dict(), self.out_dir / "best_model.pth")
                    self.logger.info(f"  ↳ new best ({best_acc:.2f}%) saved")

            if on_epoch:
                self.save_history(history)
                on_epoch(history)

        check_cancelled(stop_requested)
        if save_weights:
            torch.save(model.state_dict(), self.out_dir / "final_model.pth")
        self.save_history(history)
        if test_loader is not None:
            visualize.save_training_curves(history, self.fig_dir / "curves.png")
            self.logger.info(f"done. best test acc = {best_acc:.2f}%")
        return model, history

    def _train_one_epoch(self, model, loader, criterion, optimizer, stop_requested=None,
                         pause_requested=None, start_batch=0, partial=None, pause_state=None):
        model.train()
        total = correct = 0
        running = 0.0
        if partial:
            running = float(partial.get("loss", 0.0))
            correct = int(partial.get("correct", 0))
            total = int(partial.get("total", 0))
        pbar = tqdm(loader, desc="train", leave=False)
        for index, (images, labels) in enumerate(pbar):
            if index < start_batch:
                continue
            check_cancelled(stop_requested)
            if pause_requested and pause_requested():
                if pause_state is not None:
                    pause_state.update(batch=index, loss=running, correct=correct, total=total)
                raise TrainingPaused()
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

    def _save_pause_ckpt(self, model, optimizer, scheduler, epoch, best_acc, history, pause_state):
        batch = int(pause_state.get("batch", 0))
        torch.save({
            "model": model.state_dict(),
            "optimizer": optimizer.state_dict(),
            "scheduler": scheduler.state_dict() if scheduler else None,
            "epoch": epoch,
            "batch": batch,
            "best_acc": best_acc,
            "history": history,
            "partial": {"loss": float(pause_state.get("loss", 0.0)),
                        "correct": int(pause_state.get("correct", 0)),
                        "total": int(pause_state.get("total", 0))},
        }, str(self.ckpt_dir / "pause.pth"))
        self.save_history(history)
        self.logger.info(f"paused @ epoch {epoch} batch {batch}; pause.pth saved")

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

    def save_history(self, history: dict):
        with (self.out_dir / "history.json").open("w", encoding="utf-8") as f:
            json.dump(history, f, indent=2)
        keys = ["epoch", "train_loss", "train_acc", "test_loss", "test_acc", "lr"]
        with (self.out_dir / "history.csv").open("w", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            w.writerow(keys)
            for i in range(len(history["epoch"])):
                w.writerow([history[k][i] for k in keys])

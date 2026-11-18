"""Local single-worker training with durable state and cooperative cancellation."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import re
import threading
import time
import uuid

from fastapi import HTTPException
from mnist_lenet.datasets import ROOT, dataset_info
from mnist_lenet.training_config import to_yaml_config
from mnist_lenet.trainer import TrainingCancelled

ACTIVE = {'QUEUED', 'RUNNING', 'CANCELLING'}
JOB_ID = re.compile(r'train_[0-9a-f]{32}')


def now():
    return datetime.now(timezone.utc).isoformat()


def run_training(cfg, report, stop_requested):
    from mnist_lenet.data import build_dataloaders
    from mnist_lenet.models import build_model
    from mnist_lenet.trainer import Trainer, check_cancelled
    from mnist_lenet.utils import set_seed
    check_cancelled(stop_requested)
    set_seed(cfg['experiment']['seed'])
    loaders = build_dataloaders(cfg)
    check_cancelled(stop_requested)
    model = build_model(cfg['model']['name'], num_classes=cfg['model']['num_classes'], dropout=cfg['model'].get('dropout', 0.3))
    trainer = Trainer(cfg)
    try:
        trainer.fit(model, *loaders, on_epoch=report, stop_requested=stop_requested)
    finally:
        for handler in trainer.logger.handlers:
            handler.close()
        trainer.logger.handlers.clear()


class JobManager:
    def __init__(self, root, runner=run_training):
        self.root = Path(root).resolve()
        if not self.root.is_relative_to(ROOT):
            raise ValueError('训练目录必须位于 model-service 内')
        self.root.mkdir(parents=True, exist_ok=True)
        self.lock_file = (self.root / '.manager.lock').open('a+b')
        try:
            if os.name == 'nt':
                import msvcrt
                if self.lock_file.tell() == 0:
                    self.lock_file.write(b'0')
                    self.lock_file.flush()
                self.lock_file.seek(0)
                msvcrt.locking(self.lock_file.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.flock(self.lock_file, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            self.lock_file.close()
            raise HTTPException(503, '训练目录已由其他服务实例使用，请只运行一个模型服务') from None
        self.lock = threading.RLock()
        self.stop = threading.Event()
        self.closed = False
        self.future = None
        self.runner = runner
        self.executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix='hdr-training')
        try:
            for job in self.list():
                if job['status'] in ACTIVE:
                    self.update(job['id'], status='FAILED', error='服务重启，原训练已中断；请重新提交', finishedAt=now())
        except Exception:
            self.executor.shutdown(wait=True)
            self.lock_file.close()
            raise

    def directory(self, identifier):
        if not JOB_ID.fullmatch(identifier):
            raise HTTPException(400, '训练任务 ID 不合法')
        directory = self.root / identifier
        if not directory.resolve().is_relative_to(self.root) or directory.is_symlink():
            raise HTTPException(400, '训练目录不合法')
        return directory

    def get(self, identifier):
        with self.lock:
            path = self.directory(identifier) / 'state.json'
            if not path.is_file():
                raise HTTPException(404, '训练任务不存在')
            try:
                return json.loads(path.read_text(encoding='utf-8'))
            except (OSError, ValueError):
                raise HTTPException(503, '训练任务记录损坏或不可读') from None

    def update(self, identifier, **fields):
        with self.lock:
            job = self.get(identifier)
            job.update(fields, updatedAt=now())
            self.save(job)
            return job

    def save(self, job):
        temporary = self.directory(job['id']) / 'state.tmp'
        temporary.write_text(json.dumps(job, ensure_ascii=False, allow_nan=False), encoding='utf-8')
        # Windows readers can briefly deny replacement even though snapshots are atomic.
        for attempt in range(10):
            try:
                temporary.replace(temporary.with_name('state.json'))
                break
            except PermissionError:
                if attempt == 9:
                    raise
                time.sleep(0.02)

    def list(self):
        with self.lock:
            return sorted((self.get(p.name) for p in self.root.iterdir()
                           if JOB_ID.fullmatch(p.name) and (p / 'state.json').is_file()),
                          key=lambda row: row['createdAt'], reverse=True)

    def create(self, parameters, owner_id, owner_name):
        expected = {'datasetId', 'modelType', 'epochs', 'batchSize', 'learningRate', 'optimizer', 'scheduler', 'seed', 'experimentName', 'modelName'}
        if parameters.keys() - expected:
            raise HTTPException(400, '包含不支持的训练参数')
        try:
            cfg = to_yaml_config(parameters)
        except (ValueError, TypeError, OverflowError) as error:
            raise HTTPException(400, str(error)) from None
        with self.lock:
            if self.closed:
                raise HTTPException(503, '模型服务正在关闭')
            if self.future and not self.future.done():
                raise HTTPException(409, '已有训练任务运行中，请等待完成或先取消')
            identifier = 'train_' + uuid.uuid4().hex
            directory = self.directory(identifier)
            directory.mkdir()
            cfg['experiment'].update(name=identifier, output_dir=str(self.root))
            cfg['data'].update(cache_dir=str((ROOT / cfg['data']['cache_dir']).resolve()), allow_download=False, num_workers=0)
            cfg['device'] = 'cpu'
            job = {'id': identifier, 'name': parameters.get('experimentName') or identifier,
                   'ownerId': owner_id, 'ownerName': owner_name, 'status': 'QUEUED',
                   'createdAt': now(), 'updatedAt': now(), 'startedAt': None, 'finishedAt': None,
                   'parameters': parameters, 'config': cfg, 'datasetName': dataset_info(parameters['datasetId'])['name'],
                   'metrics': [], 'progress': 0, 'epochCount': 0, 'bestAccuracy': None, 'bestEpoch': None,
                   'error': None, 'logs': ['任务已接收，等待本机训练线程执行']}
            self.save(job)
            self.stop.clear()
            self.future = self.executor.submit(self.run, identifier)
            return self.get(identifier)

    def run(self, identifier):
        def report(history):
            columns = {'trainLoss': 'train_loss', 'testLoss': 'test_loss', 'trainAccuracy': 'train_acc', 'testAccuracy': 'test_acc', 'learningRate': 'lr'}
            rows = [{'epoch': epoch, **{key: history[value][i] for key, value in columns.items()}}
                    for i, epoch in enumerate(history['epoch'])]
            best = max(rows, key=lambda row: row['testAccuracy'])
            with self.lock:
                job = self.get(identifier)
                log = f"Epoch {rows[-1]['epoch']}/{job['parameters']['epochs']}: train_loss={rows[-1]['trainLoss']:.6f}, test_loss={rows[-1]['testLoss']:.6f}, test_acc={rows[-1]['testAccuracy']:.2f}%"
                self.update(identifier, metrics=rows, epochCount=len(rows), progress=round(len(rows) / job['parameters']['epochs'] * 100),
                            bestAccuracy=best['testAccuracy'], bestEpoch=best['epoch'], logs=(job['logs'] + [log])[-200:])
        try:
            job = self.update(identifier, status='RUNNING', startedAt=now())
            if self.stop.is_set():
                raise TrainingCancelled()
            self.runner(job['config'], report, self.stop.is_set)
            with self.lock:
                if self.stop.is_set():
                    raise TrainingCancelled()
                self.update(identifier, status='SUCCEEDED', progress=100, finishedAt=now())
        except TrainingCancelled:
            self.update(identifier, status='CANCELLED', finishedAt=now())
        except Exception as error:
            self.update(identifier, status='FAILED', error=f'{type(error).__name__}: {str(error)[:300]}', finishedAt=now())

    def cancel(self, identifier):
        with self.lock:
            job = self.get(identifier)
            if job['status'] not in ACTIVE:
                raise HTTPException(409, '该任务已结束，不能取消')
            self.stop.set()
            return self.update(identifier, status='CANCELLING')

    def close(self):
        with self.lock:
            if self.closed:
                return
            self.closed = True
            self.stop.set()
        self.executor.shutdown(wait=True)
        self.lock_file.close()

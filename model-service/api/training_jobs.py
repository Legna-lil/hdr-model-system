"""Local single-worker training with durable state, cancellation and pause/resume."""
from copy import deepcopy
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
from mnist_lenet.trainer import TrainingCancelled, TrainingPaused
from mnist_lenet.uploaded_datasets import CROSS_VALIDATION

ACTIVE = {'QUEUED', 'RUNNING', 'CANCELLING', 'PAUSING'}
CANCELLABLE = ACTIVE | {'PAUSED'}
JOB_ID = re.compile(r'train_[0-9a-f]{32}')
BASE_MODEL_ID = re.compile(r'[A-Za-z0-9][A-Za-z0-9_-]{0,74}')


def now():
    return datetime.now(timezone.utc).isoformat()


def seconds_since(timestamp):
    if not timestamp:
        return 0.0
    try:
        started = datetime.fromisoformat(timestamp)
    except (TypeError, ValueError):
        return 0.0
    if started.tzinfo is None:
        started = started.replace(tzinfo=timezone.utc)
    return max(0.0, (datetime.now(timezone.utc) - started).total_seconds())


class TrainingControl:
    """What a runner receives as its third argument.

    It stays callable (stop check) so existing runners keep working, and it
    carries the pause check plus where this execution starts from.
    """

    def __init__(self, stop, pause, resume_from=None, init_weights=None):
        self.stop = stop
        self.pause = pause
        self.resume_from = resume_from
        self.init_weights = init_weights

    def __call__(self):
        return self.stop.is_set()

    def pause_requested(self):
        return self.pause.is_set()


def default_model_resolver(model_id):
    # Works both as `uvicorn api.main:app` and as `python api/main.py`, where
    # the API modules are imported top-level instead of inside the package.
    try:
        from .experiments import ExperimentRepository
    except ImportError:
        from experiments import ExperimentRepository
    return ExperimentRepository(ROOT / 'runs').model_weights(model_id)


def _fit(cfg, loaders, report, stop_requested, *, resume_from=None, init_weights=None, pause_requested=None, save_weights=True):
    from mnist_lenet.models import build_model
    from mnist_lenet.trainer import Trainer, check_cancelled
    from mnist_lenet.utils import set_seed
    import torch

    check_cancelled(stop_requested)
    set_seed(cfg['experiment']['seed'])
    model = build_model(cfg['model']['name'], num_classes=cfg['model']['num_classes'],
                        dropout=cfg['model'].get('dropout', 0.3))
    if init_weights and not resume_from:
        state = torch.load(init_weights, map_location='cpu')
        if isinstance(state, dict) and 'model' in state:
            state = state['model']
        try:
            model.load_state_dict(state)
        except RuntimeError as error:
            raise RuntimeError(f'基础模型权重与本次模型结构不匹配：{error}') from error
    trainer = Trainer(cfg)
    try:
        _, history = trainer.fit(model, *loaders, resume_from=resume_from, on_epoch=report,
                                 stop_requested=stop_requested, pause_requested=pause_requested, save_weights=save_weights)
    finally:
        for handler in trainer.logger.handlers:
            handler.close()
        trainer.logger.handlers.clear()
    return trainer, history


def run_training(cfg, report, stop_requested):
    from mnist_lenet.data import build_dataloaders
    from mnist_lenet.trainer import check_cancelled

    check_cancelled(stop_requested)
    resume_from = getattr(stop_requested, 'resume_from', None)
    init_weights = getattr(stop_requested, 'init_weights', None)
    if cfg['data'].get('validation_strategy') == CROSS_VALIDATION:
        if resume_from:
            raise ValueError('五折交叉验证不支持断点恢复')
        _run_cross_validation(cfg, report, stop_requested, init_weights)
        return
    _fit(cfg, build_dataloaders(cfg), report, stop_requested, resume_from=resume_from,
         init_weights=init_weights, pause_requested=getattr(stop_requested, 'pause_requested', None))


def _run_cross_validation(cfg, report, stop_requested, init_weights):
    from mnist_lenet.trainer import check_cancelled
    from mnist_lenet.uploaded_datasets import cross_validation_loaders
    from mnist_lenet.visualize import save_training_curves

    folds, full = cross_validation_loaders(cfg)
    experiment = cfg['experiment']
    epochs = cfg['training']['epochs']
    total_steps = (len(folds) + 1) * epochs
    histories = []
    train_sizes = []
    validation_sizes = []

    def progress(stage, index):
        def report_stage(history):
            epoch = history['epoch'][-1]
            report(completed=index * epochs + epoch, total_steps=total_steps,
                   stage=f'{stage} Epoch {epoch}/{epochs}')
        return report_stage

    for index, (train, validation) in enumerate(folds):
        fold_cfg = deepcopy(cfg)
        fold_cfg['experiment'].update(
            name=str(index + 1),
            output_dir=str(Path(experiment['output_dir']) / experiment['name'] / 'folds'),
            seed=(experiment['seed'] + index) % 2**32,
        )
        _, history = _fit(fold_cfg, (train, validation), progress(f'第 {index + 1}/5 折', index),
                          stop_requested, init_weights=init_weights, save_weights=False)
        histories.append(history)
        train_sizes.append(len(train.dataset))
        validation_sizes.append(len(validation.dataset))

    history = {'epoch': histories[0]['epoch'], 'lr': histories[0]['lr']}
    for key, sizes in (('train_loss', train_sizes), ('train_acc', train_sizes),
                       ('test_loss', validation_sizes), ('test_acc', validation_sizes)):
        history[key] = [sum(fold[key][epoch] * size for fold, size in zip(histories, sizes)) / sum(sizes)
                        for epoch in range(epochs)]

    trainer, _ = _fit(cfg, (full, None), progress('全量训练', len(folds)),
                      stop_requested, init_weights=init_weights)
    check_cancelled(stop_requested)
    trainer.save_history(history)
    save_training_curves(history, trainer.fig_dir / 'curves.png')
    report(history)


def _is_cross_validation(job):
    return job.get('config', {}).get('data', {}).get('validation_strategy') == CROSS_VALIDATION


class JobManager:
    def __init__(self, root, runner=run_training, resolver=None):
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
        self.pause_event = threading.Event()
        self.closed = False
        self.future = None
        self.runner = runner
        self.resolver = resolver or default_model_resolver
        self.executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix='hdr-training')
        try:
            for job in self.list():
                if job['status'] in ACTIVE:
                    self.recover(job)
        except Exception:
            self.executor.shutdown(wait=True)
            self.lock_file.close()
            raise

    def checkpoint(self, identifier):
        """Mid-epoch pause point wins over the last completed epoch."""
        directory = self.directory(identifier)
        pause = directory / 'checkpoints' / 'pause.pth'
        last = directory / 'checkpoints' / 'last.pth'
        return pause if pause.is_file() else last

    def recover(self, job):
        """A restart never continues by itself; keep the last checkpoint resumable."""
        checkpoint = self.checkpoint(job['id'])
        if _is_cross_validation(job):
            self.update(job['id'], status='FAILED', error='服务重启，五折交叉验证已中断；请重新提交', finishedAt=now())
        elif checkpoint.is_file():
            self.update(job['id'], status='PAUSED', pausedAt=now(),
                        logs=(job.get('logs') or [])[-199:] + ['服务重启，训练已中断；可从最后一个断点恢复'])
        else:
            self.update(job['id'], status='FAILED', error='服务重启，原训练已中断且没有可用断点；请重新提交', finishedAt=now())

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
        expected = {'datasetId', 'modelType', 'epochs', 'batchSize', 'learningRate', 'optimizer',
                    'scheduler', 'seed', 'experimentName', 'modelName', 'baseModelId', 'validationStrategy'}
        if parameters.keys() - expected:
            raise HTTPException(400, '包含不支持的训练参数')
        base_model_id = parameters.get('baseModelId') or None
        training_parameters = {key: value for key, value in parameters.items() if key != 'baseModelId'}
        base_model = None
        if base_model_id:
            if not isinstance(base_model_id, str) or not BASE_MODEL_ID.fullmatch(base_model_id):
                raise HTTPException(400, '基础模型 ID 格式不合法')
            base_model = self.resolver(base_model_id)
            if not base_model:
                raise HTTPException(400, '基础模型没有可用的权重文件，无法继续训练')
            # Cross-dataset fine-tuning is allowed (for example MNIST weights
            # continuing on EMNIST); only the dataset/architecture pair has to
            # be a supported training combination, which to_yaml_config checks.
        try:
            cfg = to_yaml_config(training_parameters, owner_id=owner_id)
        except (ValueError, TypeError, OverflowError) as error:
            raise HTTPException(400, str(error)) from None
        with self.lock:
            if self.closed:
                raise HTTPException(503, '模型服务正在关闭')
            if self.future and not self.future.done():
                raise HTTPException(409, '已有训练任务运行中，请等待完成、暂停或先取消')
            identifier = 'train_' + uuid.uuid4().hex
            directory = self.directory(identifier)
            directory.mkdir()
            cfg['experiment'].update(name=identifier, output_dir=str(self.root))
            cfg['data'].update(cache_dir=str((ROOT / cfg['data']['cache_dir']).resolve()), allow_download=False, num_workers=0)
            cfg['device'] = 'cpu'
            if cfg['data'].get('validation_strategy') is not None:
                training_parameters['validationStrategy'] = cfg['data']['validation_strategy']
            job = {'id': identifier, 'name': training_parameters.get('experimentName') or identifier,
                   'ownerId': owner_id, 'ownerName': owner_name, 'status': 'QUEUED',
                   'createdAt': now(), 'updatedAt': now(), 'startedAt': None, 'finishedAt': None, 'pausedAt': None,
                   'parameters': {**training_parameters, 'baseModelId': base_model_id},
                   'baseModel': ({'modelId': base_model['modelId'], 'name': base_model['name'],
                                  'datasetId': base_model.get('datasetId'),
                                  'experimentId': base_model['experimentId'], 'relative': base_model['relative']}
                                 if base_model else None),
                   'config': cfg, 'datasetName': dataset_info(training_parameters['datasetId'], owner_id=owner_id)['name'],
                   'metrics': [], 'progress': 0, 'epochCount': 0, 'bestAccuracy': None, 'bestEpoch': None,
                   'etaSeconds': None, 'error': None, 'logs': ['任务已接收，等待本机训练线程执行']}
            self.save(job)
            self.stop.clear()
            self.pause_event.clear()
            self.future = self.executor.submit(self.run, identifier)
            return self.get(identifier)

    def run(self, identifier, resume=False):
        def report(history=None, *, completed=None, total_steps=None, stage=None):
            if history is None:
                with self.lock:
                    job = self.get(identifier)
                    elapsed = seconds_since(job.get('startedAt'))
                    self.update(identifier, progress=min(99, round(completed / total_steps * 100)),
                                etaSeconds=round(elapsed / completed * (total_steps - completed)),
                                logs=(job['logs'] + [stage])[-200:])
                return
            columns = {'trainLoss': 'train_loss', 'testLoss': 'test_loss', 'trainAccuracy': 'train_acc', 'testAccuracy': 'test_acc', 'learningRate': 'lr'}
            rows = [{'epoch': epoch, **{key: history[value][i] for key, value in columns.items()}}
                    for i, epoch in enumerate(history['epoch'])]
            best = max(rows, key=lambda row: row['testAccuracy'])
            with self.lock:
                job = self.get(identifier)
                log = f"Epoch {rows[-1]['epoch']}/{job['parameters']['epochs']}: train_loss={rows[-1]['trainLoss']:.6f}, test_loss={rows[-1]['testLoss']:.6f}, test_acc={rows[-1]['testAccuracy']:.2f}%"
                total = job['parameters']['epochs']
                elapsed = seconds_since(job.get('startedAt'))
                eta = round(elapsed / len(rows) * max(0, total - len(rows))) if rows and total else None
                self.update(identifier, metrics=rows, epochCount=len(rows), progress=(99 if _is_cross_validation(job) else round(len(rows) / total * 100)),
                            bestAccuracy=best['testAccuracy'], bestEpoch=best['epoch'], etaSeconds=eta,
                            logs=(job['logs'] + [log])[-200:])
        try:
            job = self.get(identifier)
            self.update(identifier, status='RUNNING', startedAt=job.get('startedAt') or now(), pausedAt=None, error=None, etaSeconds=None)
            if self.stop.is_set():
                raise TrainingCancelled()
            if resume:
                checkpoint = self.checkpoint(identifier)
                if not checkpoint.is_file():
                    raise RuntimeError('该任务没有保存断点，无法恢复')
                control = TrainingControl(self.stop, self.pause_event, resume_from=checkpoint)
            else:
                init_weights = None
                base = job.get('baseModel')
                if base:
                    resolved = self.resolver(base['modelId'])
                    if not resolved:
                        raise RuntimeError('基础模型权重已不可用，无法继续训练')
                    init_weights = resolved['path']
                control = TrainingControl(self.stop, self.pause_event, init_weights=init_weights)
            self.runner(job['config'], report, control)
            with self.lock:
                if self.stop.is_set():
                    raise TrainingCancelled()
                self.update(identifier, status='SUCCEEDED', progress=100, finishedAt=now(), etaSeconds=0)
        except TrainingPaused:
            if self.stop.is_set():
                self.update(identifier, status='CANCELLED', finishedAt=now(), etaSeconds=None)
            else:
                job = self.get(identifier)
                self.update(identifier, status='PAUSED', pausedAt=now(), etaSeconds=None,
                            logs=(job['logs'] + [f"训练已暂停于第 {job['epochCount']} 轮；可从断点恢复"])[-200:])
        except TrainingCancelled:
            self.update(identifier, status='CANCELLED', finishedAt=now(), etaSeconds=None)
        except Exception as error:
            self.update(identifier, status='FAILED', error=f'{type(error).__name__}: {str(error)[:300]}', finishedAt=now(), etaSeconds=None)

    def pause(self, identifier):
        with self.lock:
            job = self.get(identifier)
            if _is_cross_validation(job):
                raise HTTPException(409, '五折交叉验证不支持暂停和恢复')
            if job['status'] == 'PAUSING':
                return job
            if job['status'] != 'RUNNING':
                raise HTTPException(409, '只有正在运行的任务可以暂停')
            self.pause_event.set()
            return self.update(identifier, status='PAUSING', etaSeconds=None)

    def remove_snapshot(self, identifier, snapshot_id):
        with self.lock:
            job = self.get(identifier)
            snapshots = job.get('snapshots') or []
            entry = next((item for item in snapshots if item.get('id') == snapshot_id), None)
            if entry is None:
                raise HTTPException(404, '权重快照不存在')
            directory = self.directory(identifier)
            file = (directory / str(entry.get('file') or '')).resolve()
            if not file.is_relative_to(directory):
                raise HTTPException(503, '快照路径不合法')
            try:
                file.unlink(missing_ok=True)
            except OSError:
                raise HTTPException(503, '快照文件删除失败，请检查文件占用后重试') from None
            self.update(identifier, snapshots=[item for item in snapshots if item.get('id') != snapshot_id],
                        logs=(job.get('logs') or [])[-199:] + [f"已删除权重快照 {snapshot_id}"])
            return entry

    def snapshot(self, identifier, source):
        """Persist the current best or latest weights without stopping training."""
        source = (source or '').strip().lower()
        if source not in ('best', 'current'):
            raise HTTPException(400, '权重来源必须是 best 或 current')
        import shutil
        import torch
        with self.lock:
            job = self.get(identifier)
            if _is_cross_validation(job):
                raise HTTPException(409, '五折交叉验证使用成功后发布的全量训练权重')
            if job['status'] not in ('RUNNING', 'PAUSING', 'PAUSED'):
                raise HTTPException(409, '只有未结束的任务可以存储中间权重')
            directory = self.directory(identifier)
            epoch, accuracy = job.get('bestEpoch'), job.get('bestAccuracy')
            if source == 'best':
                origin = directory / 'best_model.pth'
                if not origin.is_file():
                    raise HTTPException(409, '还没有最佳权重，至少完成一轮后再存')
            else:
                origin = self.checkpoint(identifier)
                if not origin.is_file():
                    raise HTTPException(409, '还没有可保存的权重，至少完成一轮后再存')
                try:
                    state = torch.load(origin, map_location='cpu')
                except (OSError, RuntimeError, EOFError, ValueError):
                    raise HTTPException(503, '权重文件正在写入，请稍后重试') from None
                if not isinstance(state, dict) or 'model' not in state:
                    raise HTTPException(503, '权重文件格式不完整，请稍后重试')
                epoch, accuracy = state.get('epoch'), None
            snapshots = directory / 'snapshots'
            snapshots.mkdir(exist_ok=True)
            existing = job.get('snapshots') or []
            name = f"E{int(epoch or 0)}-{source}-{datetime.now().strftime('%Y%m%d-%H%M%S')}-{len(existing) + 1}.pth"
            target = snapshots / name
            try:
                if source == 'best':
                    shutil.copy2(origin, target)
                else:
                    torch.save(state['model'], target)
            except (OSError, RuntimeError):
                raise HTTPException(503, '权重文件正在写入，请稍后重试') from None
            entry = {'id': f'snap{len(existing) + 1}', 'source': source, 'epoch': epoch,
                     'accuracy': accuracy, 'file': f'snapshots/{name}',
                     'sizeBytes': target.stat().st_size, 'createdAt': now()}
            job = self.update(identifier, snapshots=existing + [entry],
                              logs=(job.get('logs') or [])[-199:] + [f"已存储{('最佳' if source == 'best' else '当前')}权重快照 E{int(epoch or 0)}"])
            return entry

    def resume(self, identifier):
        with self.lock:
            job = self.get(identifier)
            if _is_cross_validation(job):
                raise HTTPException(409, '五折交叉验证不支持暂停和恢复')
            if job['status'] != 'PAUSED':
                raise HTTPException(409, '只有已暂停的任务可以恢复')
            if self.closed:
                raise HTTPException(503, '模型服务正在关闭')
            if self.future and not self.future.done():
                raise HTTPException(409, '已有训练任务运行中，请等待完成或暂停后再恢复')
            checkpoint = self.checkpoint(identifier)
            if not checkpoint.is_file():
                raise HTTPException(409, '该任务没有保存断点，无法恢复；请重新提交')
            self.stop.clear()
            self.pause_event.clear()
            self.update(identifier, status='QUEUED', finishedAt=None, error=None, etaSeconds=None,
                        logs=(job['logs'] + [f"从第 {job['epochCount']} 轮断点恢复训练"])[-200:])
            self.future = self.executor.submit(self.run, identifier, True)
            return self.get(identifier)

    def cancel(self, identifier):
        with self.lock:
            job = self.get(identifier)
            if job['status'] == 'PAUSED':
                return self.update(identifier, status='CANCELLED', finishedAt=now(), etaSeconds=None)
            if job['status'] not in ACTIVE:
                raise HTTPException(409, '该任务已结束，不能取消')
            self.stop.set()
            return self.update(identifier, status='CANCELLING', etaSeconds=None)

    def close(self):
        with self.lock:
            if self.closed:
                return
            self.closed = True
            self.stop.set()
        self.executor.shutdown(wait=True)
        self.lock_file.close()

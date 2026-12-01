"""Local single-model inference API. Run from model-service with uvicorn api.main:app."""
from contextlib import asynccontextmanager
import io
from pathlib import Path
import threading
import os
import tempfile

from fastapi import FastAPI, File, Form, HTTPException, Query, Request, UploadFile
from PIL import Image, UnidentifiedImageError
from pydantic import BaseModel, Field, ConfigDict
import torch

from mnist_lenet.inference import Predictor
from mnist_lenet.datasets import dataset_catalog
from mnist_lenet.models import model_capabilities
from mnist_lenet.training_config import training_options
from mnist_lenet import uploaded_datasets
from mnist_lenet.uploaded_datasets import DatasetLimitError, DatasetNotFound, import_dataset
if __package__:
    from .experiments import ExperimentRepository, DELETED_MODEL_MARKER
    from .training_jobs import JobManager
else:
    from experiments import ExperimentRepository, DELETED_MODEL_MARKER
    from training_jobs import JobManager

ROOT = Path(__file__).resolve().parents[1]
JOBS_ROOT = Path(os.environ.get('HDR_TRAINING_ROOT', ROOT / 'runs/online'))
jobs_lock = threading.Lock()
MAX_BYTES = 2 * 1024 * 1024
TEMP_DIR = ROOT / ".runtime/tmp"
TEMP_DIR.mkdir(parents=True, exist_ok=True)
tempfile.tempdir = str(TEMP_DIR)


@asynccontextmanager
async def lifespan(app: FastAPI):
    torch.set_num_threads(2)
    app.state.predictor = Predictor(ROOT / "runs/lenet_mnist/config.yaml", ROOT / "runs/lenet_mnist/best_model.pth")
    app.state.jobs = None
    try:
        yield
    finally:
        if app.state.jobs is not None:
            app.state.jobs.close()
        del app.state.predictor


app = FastAPI(title="HDR LeNet inference", lifespan=lifespan)


@app.post('/predict-sequence')
def predict_sequence(request: Request, file: UploadFile = File(...), modelId: str = Form('lenet-mnist-001')):
    from mnist_lenet.sequence import recognize_sequence
    return predict_segmented(request, file, modelId, recognize_sequence)


@app.post('/predict-scattered')
def predict_scattered(request: Request, file: UploadFile = File(...), modelId: str = Form('lenet-mnist-001')):
    from mnist_lenet.scattered import recognize_scattered
    return predict_segmented(request, file, modelId, recognize_scattered)


def predict_segmented(request, file, model_id, recognize):
    content = file.file.read(MAX_BYTES + 1)
    if len(content) > MAX_BYTES:
        raise HTTPException(413, '图片不能超过2 MB')
    if file.content_type != 'image/png':
        raise HTTPException(400, '仅支持PNG图片')
    try:
        with Image.open(io.BytesIO(content)) as image:
            if image.format != 'PNG' or max(image.size) > 4096:
                raise ValueError('请上传宽高不超过4096的PNG图片')
            image.load()
            return recognize(selected_predictor(request, model_id), image, model_id)
    except (ValueError, OSError, Image.DecompressionBombError) as error:
        raise HTTPException(400, str(error)) from None


@app.post('/predict-ordered')
def predict_ordered(request: Request, files: list[UploadFile] = File(...), modelId: str = Form('lenet-mnist-001')):
    if not 1 <= len(files) <= 8:
        raise HTTPException(400, '请按书写顺序提交 1–8 张单数字图片')
    predictor = selected_predictor(request, modelId)
    digits = []
    for file in files:
        if file.content_type != 'image/png':
            raise HTTPException(400, '仅支持 PNG 图片')
        content = file.file.read(256 * 1024 + 1)
        if len(content) > 256 * 1024:
            raise HTTPException(413, '单张图片不能超过 256 KB')
        try:
            with Image.open(io.BytesIO(content)) as image:
                if image.format != 'PNG' or max(image.size) > 512:
                    raise ValueError('请上传宽高不超过 512 像素的 PNG 图片')
                result = predictor.predict(image)
                digits.append({**result, 'modelId': modelId})
        except (ValueError, OSError, Image.DecompressionBombError) as error:
            raise HTTPException(400, f'第 {len(digits) + 1} 位图片不可识别') from error
    return {'text': ''.join(str(digit['prediction']) for digit in digits), 'digits': digits, 'modelId': modelId}


class Prediction(BaseModel):
    prediction: int = Field(ge=0, le=9)
    confidence: float = Field(ge=0, le=1)
    probabilities: list[float] = Field(min_length=10, max_length=10)
    modelId: str


@app.get("/health")
def health(request: Request):
    if not getattr(request.app.state, "predictor", None):
        raise HTTPException(503, "模型未加载")
    return {"status": "UP", "modelLoaded": True, "modelId": "lenet-mnist-001"}


@app.post("/predict", response_model=Prediction)
def predict(request: Request, file: UploadFile = File(...), modelId: str = Form('lenet-mnist-001')):
    if file.content_type != "image/png":
        raise HTTPException(400, "仅支持 PNG 图片")
    content = file.file.read(MAX_BYTES + 1)
    if len(content) > MAX_BYTES:
        raise HTTPException(413, "图片不能超过 2 MB")
    if not content:
        raise HTTPException(400, "图片文件不能为空")
    try:
        with Image.open(io.BytesIO(content)) as image:
            if image.format != "PNG":
                raise ValueError("文件内容不是 PNG 图片")
            if image.width > 4096 or image.height > 4096:
                raise ValueError("图片宽高不能超过 4096 像素")
            image.load()
            result = selected_predictor(request, modelId).predict(image)
            result['modelId'] = modelId
            return result
    except (UnidentifiedImageError, OSError, Image.DecompressionBombError):
        raise HTTPException(400, "图片格式错误或文件已损坏") from None
    except ValueError as error:
        raise HTTPException(400, str(error)) from None

experiments = ExperimentRepository(ROOT / "runs", online_root=JOBS_ROOT)


def selected_predictor(request, model_id):
    if model_id == 'lenet-mnist-001':
        return request.app.state.predictor
    snapshot = experiments.snapshot_model(model_id)
    if snapshot is not None:
        if snapshot['config'] is None:
            raise HTTPException(503, '快照对应的训练配置缺失')
        config_path, checkpoint_path = snapshot['config'], snapshot['path']
    else:
        catalog = experiments.catalog()
        experiment_id = next((key for key, info in catalog.items() if info['modelId'] == model_id), None)
        if experiment_id is None:
            raise HTTPException(404, '模型不存在或训练尚未成功')
        directory = experiments.directory(experiment_id)
        if (directory / DELETED_MODEL_MARKER).exists():
            raise HTTPException(404, '模型已删除')
        strategy = catalog[experiment_id].get('validationStrategy')
        checkpoint = 'final_model.pth' if strategy == uploaded_datasets.CROSS_VALIDATION else 'best_model.pth'
        config_path = experiments.file(directory, 'config.yaml')
        checkpoint_path = experiments.file(directory, checkpoint)
    try:
        predictor = Predictor(config_path, checkpoint_path)
        with torch.inference_mode():
            output = predictor.model(torch.zeros(1, 1, 28, 28))
        if output.shape != (1, 10) or not torch.isfinite(output).all() or predictor.std <= 0:
            raise ValueError('模型不支持单数字十分类')
        return predictor
    except (OSError, ValueError, RuntimeError, KeyError, TypeError) as error:
        raise HTTPException(503, '模型权重缺失、损坏或不兼容') from error


@app.get('/models/{model_id}/ready')
def model_ready(model_id: str, request: Request):
    selected_predictor(request, model_id)
    return {'modelId': model_id, 'ready': True}


@app.get("/experiments")
def experiment_list():
    return experiments.list()


@app.get("/experiments/{experiment_id}")
def experiment_detail(experiment_id: str):
    return experiments.detail(experiment_id)


@app.get("/models")
def models(request: Request):
    return experiments.models(request.app.state.predictor.checkpoint_path)


@app.get("/datasets")
def datasets():
    return dataset_catalog()


@app.get("/model-types")
def model_types():
    return model_capabilities()


@app.get("/training/options")
def options(ownerId: int | None = Query(None, gt=0)):
    return training_options(ownerId)


@app.post("/training/datasets")
def upload_dataset(file: UploadFile = File(...), name: str = Form(...),
                   validateOnly: bool = Form(True), ownerId: int = Form(..., gt=0)):
    if Path(file.filename or "").suffix.lower() != ".zip":
        raise HTTPException(400, "请选择 ZIP 数据集")
    try:
        return import_dataset(file.file, name, ownerId, validateOnly)
    except DatasetLimitError as error:
        raise HTTPException(413, str(error)) from None
    except ValueError as error:
        raise HTTPException(400, str(error)) from None


def dataset_error(error):
    if isinstance(error, DatasetNotFound):
        raise HTTPException(404, str(error)) from None
    if isinstance(error, DatasetLimitError):
        raise HTTPException(413, str(error)) from None
    raise HTTPException(400, str(error)) from None


@app.get('/admin/datasets')
def admin_datasets():
    """Every custom dataset (all accounts). Admin-only access is enforced by the Java gateway."""
    return uploaded_datasets.list_datasets()


class DatasetCreateRequest(BaseModel):
    model_config = ConfigDict(extra='forbid', strict=True)
    name: str = Field(min_length=1, max_length=64)
    ownerId: int = Field(gt=0)


@app.post('/admin/datasets', status_code=201)
def admin_create_dataset(body: DatasetCreateRequest):
    try:
        return uploaded_datasets.create_dataset(body.name, body.ownerId)
    except DatasetLimitError as error:
        raise HTTPException(413, str(error)) from None
    except ValueError as error:
        raise HTTPException(400, str(error)) from None


@app.get('/admin/datasets/{dataset_id}/images')
def admin_dataset_images(dataset_id: str, split: str = 'train', page: int = 1,
                         size: int = 60, label: str = 'all'):
    try:
        return uploaded_datasets.image_page(dataset_id, split, page, size, label)
    except (DatasetNotFound, DatasetLimitError, ValueError) as error:
        dataset_error(error)


class DatasetImagesRequest(BaseModel):
    model_config = ConfigDict(extra='forbid', strict=True)
    split: str = "train"
    names: list[str] = Field(min_length=1, max_length=200)


@app.post('/admin/datasets/{dataset_id}/images')
def admin_add_dataset_images(dataset_id: str, split: str = Form("train"), label: int = Form(..., ge=0, le=9),
                             files: list[UploadFile] = File(...)):
    if not 1 <= len(files) <= 200:
        raise HTTPException(400, '一次最多添加 200 张图片')
    try:
        return uploaded_datasets.add_images(dataset_id, split, label, files)
    except DatasetLimitError as error:
        raise HTTPException(413, str(error)) from None
    except DatasetNotFound as error:
        raise HTTPException(404, str(error)) from None
    except ValueError as error:
        raise HTTPException(400, str(error)) from None


@app.delete('/admin/datasets/{dataset_id}/images')
def admin_delete_dataset_images(dataset_id: str, body: DatasetImagesRequest):
    try:
        return uploaded_datasets.delete_images(dataset_id, body.split, body.names)
    except DatasetLimitError as error:
        raise HTTPException(413, str(error)) from None
    except DatasetNotFound as error:
        raise HTTPException(404, str(error)) from None
    except ValueError as error:
        raise HTTPException(400, str(error)) from None


def jobs(request: Request):
    with jobs_lock:
        if request.app.state.jobs is None:
            request.app.state.jobs = JobManager(JOBS_ROOT)
        return request.app.state.jobs


class TrainingRequest(BaseModel):
    model_config = ConfigDict(extra='forbid', strict=True)
    parameters: dict
    ownerId: int = Field(gt=0)
    ownerName: str = Field(min_length=1, max_length=32)


@app.post('/training/jobs', status_code=202)
def start_training(body: TrainingRequest, request: Request):
    return jobs(request).create(body.parameters, body.ownerId, body.ownerName)


@app.get('/training/jobs')
def training_jobs(request: Request):
    return jobs(request).list()


@app.get('/training/jobs/{identifier}')
def training_job(identifier: str, request: Request):
    return jobs(request).get(identifier)


@app.post('/training/jobs/{identifier}/cancel')
def cancel_training(identifier: str, request: Request):
    return jobs(request).cancel(identifier)


@app.post('/training/jobs/{identifier}/pause')
def pause_training(identifier: str, request: Request):
    return jobs(request).pause(identifier)


@app.post('/training/jobs/{identifier}/resume')
def resume_training(identifier: str, request: Request):
    return jobs(request).resume(identifier)


class SnapshotRequest(BaseModel):
    model_config = ConfigDict(extra='forbid', strict=True)
    source: str


@app.post('/training/jobs/{identifier}/snapshots', status_code=201)
def snapshot_training(identifier: str, body: SnapshotRequest, request: Request):
    return jobs(request).snapshot(identifier, body.source)


@app.delete('/training/jobs/{identifier}/snapshots/{snapshot_id}')
def remove_snapshot(identifier: str, snapshot_id: str, request: Request):
    return jobs(request).remove_snapshot(identifier, snapshot_id)


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host="127.0.0.1", port=8000)

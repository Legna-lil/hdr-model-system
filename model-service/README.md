# mnist-lenet

LeNet 训练 / 评估 / 推理工具箱（配套 Flask 手写数字 demo）。

## 快速开始

```bash
pip install -e .                # 装本包及依赖
# 或者直接跑（脚本里已加 sys.path 兜底）

# 训练（默认配置，10 epoch，输出到 runs/lenet_mnist/）
python scripts/train.py

# 覆盖超参
python scripts/train.py --set training.lr=0.0005 training.epochs=20

# 用别的实验名，避免覆盖
python scripts/train.py --set experiment.name=lenet_lr5e-4 training.lr=0.0005

# 断点续训
python scripts/train.py --resume runs/lenet_mnist/checkpoints/last.pth

# 评估
python scripts/evaluate.py --checkpoint runs/lenet_mnist/best_model.pth

# 单图预测（本地测试，和 Flask 服务的预处理完全一致）
python scripts/predict.py --checkpoint runs/lenet_mnist/best_model.pth --image digit.png
```

## 输出目录结构

```
runs/lenet_mnist/
├── config.yaml                # 本次训练用的完整配置（含命令行覆盖）
├── best_model.pth             # 纯 state_dict，供 Flask / 部署侧加载
├── final_model.pth            # 最后一轮
├── history.json / history.csv # 每轮 loss / acc / lr
├── checkpoints/
│   ├── best.pth               # 含 model+optimizer+scheduler+history，可续训
│   └── last.pth
├── logs/train.log
└── figures/
    ├── curves.png
    ├── confusion_matrix.png   # evaluate.py 生成
    └── sample_predictions.png # evaluate.py 生成
```

## 和 Flask 服务对接

把 `runs/lenet_mnist/best_model.pth` 拷到 Flask 项目的
`models/exp2/lenet_mnist.pth`，服务端代码不用改。

`data.normalize_mean / normalize_std` 在训练、评估、推理三处共用
同一个配置来源，避免"训练和部署参数对不上"的经典坑。

## 加入新模型

`src/mnist_lenet/models.py`：

```python
@register_model("mlp")
class MLP(nn.Module):
    ...
```

配置里 `model.name: mlp` 即可。训练脚本、评估脚本不需要改动。
## PC 管理平台推理服务

原训练工具箱保留；新增的 HTTP 与 CLI 共用 src/mnist_lenet/inference.py，不改变训练算法或已有权重。实际评估脚本名称为 scripts/evalutate.py（原文件名保留），默认配置中的 Epoch 为 50；上方原始说明的 evaluate.py 和 10 Epoch 与文件实际情况不同。

激活已有 Conda 环境后，在本目录运行：

~~~powershell
conda activate D:\miniconda3\envs\hdr-model
python -m uvicorn api.main:app --host 127.0.0.1 --port 8000
~~~

GET /health 仅在固定权重成功加载后返回健康状态。POST /predict 使用 multipart/form-data 的 file 字段接收 PNG（最大 2 MB、宽高不超过 4096），返回 prediction、confidence、10 类 probabilities 和 modelId。支持下述在线训练接口；动态模型切换尚未实现。

配置与权重固定读取 runs/lenet_mnist/config.yaml 和 best_model.pth，使用 CPU、model.eval() 和 torch.inference_mode()。支持白底深色数字、黑底白色数字、透明背景，按前景裁剪、保持宽高比缩至最长边 20，再居中至 28×28，并沿用配置中的 mean=0.1387、std=0.3881。该预处理与原 CLI 的强制 20×20 缩放不同，网页效果须独立验证。

~~~powershell
python scripts/verify_model.py
python -m unittest discover -s tests -v
python scripts/predict.py --checkpoint runs/lenet_mnist/best_model.pth --config runs/lenet_mnist/config.yaml --image .runtime/digit-7.png
~~~

verify_model.py 使用本地完整 MNIST 测试集、原数据变换和原权重评估，写结果与测试图片至 .runtime，不重新训练或写入 runs。临时上传文件也限定到 .runtime/tmp。模型与测试集必须已存在；API 不会自行下载数据或接受外部模型路径。

## 只读实验信息接口

GET /experiments、GET /experiments/{experimentId}、GET /models 读取已登记的 runs/lenet_mnist 实验及 runs/online 下成功完成的在线任务，展示完整历史指标、配置与权重元信息，不加载训练 checkpoint、不启动训练、不支持任意本地路径。

历史指标由 history.json 计算，准确率为 0–100；缺失可选指标返回 null，必需配置/历史缺失或损坏返回 503。模型版本与训练时间未记录时为 null，文件修改时间单独展示。MNIST 数据集标识来自现有 ParquetMNIST 训练管线。模型列表把 best、final 与训练 checkpoint 归为同一实验模型，实际活跃权重通过当前 Predictor 的加载路径确定。

在三个本地服务均启动后，可运行 python scripts/verify_experiment_http.py，逐条比对历史文件与经过 Spring Boot、Vite 的 JSON，并回归真实数字预测。

## 在线训练

POST /training/jobs 接收 parameters、ownerId、ownerName；GET /training/jobs 与 GET /training/jobs/{id} 查询，POST /training/jobs/{id}/cancel 请求取消。身份由 Spring Boot 认证后填写；Python 服务仅绑定回环地址，不对外暴露，不能作为独立鉴权入口。

单进程单训练线程，忙时409，不排队。在线任务复用原 Trainer，使用 CPU、本地已登记数据，不下载数据；完整 Epoch 后保存真实指标，批次间检查取消。任务状态为 QUEUED / RUNNING / CANCELLING / SUCCEEDED / CANCELLED / FAILED，服务重启后未完成任务标记失败，不自动续训。日志和状态持久化于 runs/online/train_<UUID>/，成功产物含配置、history、权重与 checkpoint。任务名仅展示，不作为文件路径。默认50轮，初次建议1轮。

使用现有 Conda 环境启动 python main.py，或 python -m uvicorn api.main:app --host 127.0.0.1 --port 8000。必须单 worker，不使用 reload；目录锁防止多个服务管理同一训练目录。训练结束不会自动加载新模型，原 best_model.pth 继续推理。运行产物按需备份，不应全部提交 Git；本次没有修改忽略规则。

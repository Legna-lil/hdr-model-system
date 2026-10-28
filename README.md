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
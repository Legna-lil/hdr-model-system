# 新增手写数字数据集指南

内置数据集为 **MNIST** 和 **EMNIST MNIST（`emnist_mnist`）**，均可用于 LeNet 和 Small CNN。PC 模型训练页支持管理员导入手写数字图片，所有登录账号都可以用自定义数据集训练或微调。EMNIST Digits 是另一份子集，本文后面的 `custom_digits` 是通过代码接入 Parquet 的独立扩展示例。

## 通过网页导入自定义数据集

自定义数据集的导入与维护只有管理员可以操作；普通用户看不到导入入口，直接请求也会被拒绝（403）。管理员有两个入口：**「模型训练 → 数据集 → 导入自定义数据集」**，或 **「管理 → 自定义数据集 → 导入 ZIP」**（导入成功后直接进入新数据集的详情页）。

1. 用管理员账号登录 PC 网页，打开上述任一入口，下载 ZIP 目录模板。
2. 两种目录结构任选其一：
   - 未划分：顶层 `0/` 到 `9/`，系统按每类约 8/2 自动分出训练集和测试集（只有一张的类别留在训练集）。
   - 显式划分：顶层 `train/` 与 `test/`，各自下面再放 `0–9`；训练集和测试集必须同时存在，不能和顶层 0–9 混用。
   - 两种结构都可以在十个类别（或 train/test）目录外再套一层文件夹。
3. 每张图片只写一个数字，并且**必须已经符合数据集标准**：28×28 像素、8 位灰度 PNG（黑底白字，数字居中）。系统不再缩放、不再裁剪，尺寸或格式不符的文件会让整批导入失败。整个数据集至少 20 张去重后的有效图片，0–9 每个数字至少 1 张，训练集必须覆盖十类，测试集不能为空。
4. 填写名称并选择 ZIP，点击「预检 ZIP」。检查每类样本数、缩略图、去重数、划分方式和实际训练/测试数量。
5. 点击「确认导入」。从模型训练入口导入时会刷新训练选项并选中该数据集，可以直接开始训练或微调；从管理入口导入时会跳到数据集详情页。首次检查流程可设 1 个 Epoch。
6. 导入后可在左侧「管理 → 自定义数据集」点「详情」进入独立详情页，查看和编辑图片。

ZIP 上限为 10 MiB，解压后总量上限为 80 MiB，最多 4,000 个条目。导入时读取图像而非将路径解压到磁盘，校验尺寸、模式（8 位灰度）、实际编码、标签、空白图和重复。白底黑字的 28×28 灰度图会自动反色（逐像素取补，不改变分辨率）；RGB/RGBA/调色板图、JPEG、其他尺寸一律拒绝。像素完全相同且标签相同的图片合并，标签冲突、以及同一张图同时出现在训练集和测试集时拒绝导入。标签由用户选定的目录给出，预检缩略图供人工核对。

显式划分原样保留；未划分时固定随机种子按类别约 80/20 划分，单张的类别留在训练集，每类至少留一张测试图。均值和标准差只从训练划分计算。训练监控将上传数据集的评估显示为验证结果。兼容接口仍使用原来的 `testLoss`、`testAccuracy` 字段，这些值用于选最佳轮次。需要可报告的独立测试成绩时应另备测试样本。

导入的数据保存在 `model-service/.runtime/uploaded-datasets/custom_<id>/`，包括 `index.json`、`images/`（按 `<train|validation>/<0–9>/<hash>.png` 存放 28×28 图片）、`train.npz` 和 `validation.npz`。npz 是训练读取的派生数据，图片目录是增删时的数据源。这是本地持久目录，已由现有 Git 忽略规则排除，应与账号数据库一起保留。服务重启后仍可使用。相同名称再次导入相同内容时复用数据集 ID。训练配置和实验详情记录数据集 ID 与版本。自定义数据集由管理员维护、所有登录账号共享，普通用户只能选用，不能导入或增删。

## 管理已导入的自定义数据集

左侧「管理 → 自定义数据集」只对管理员显示，只列自定义数据集（内置 MNIST / EMNIST 不在其中）。点「详情」进入独立页面（URL 为 `/datasets/<id>`），页面上有「返回数据集列表」按钮。

- 可以「新建数据集」先得到一个空数据集，再逐张添加图片；不需要先准备 ZIP。
- 列表给出每个数据集的名称、训练集与测试集图片数、图片总数、训练状态和更新时间。
- 详情页工具栏「格式说明」用弹窗列出图片规格（28×28、灰度 PNG、黑底白字）并给出可下载的 28×28 示例；下方是「训练集 / 测试集」切换与文件管理式网格，每张图下方标注 `label: {数字}`。测试集对应导入时的留出划分，或自动 8/2 分出的测试部分。页面按单屏排布：概况压缩成两行，每页 30 张，图片格与分页占满剩余高度。
- 添加：先选标签 0–9，再选择 1–20 张 PNG（单张 ≤ 2 MiB）。文件必须已是 28×28 灰度 PNG；服务端只做格式校验与白底反色，不做缩放或裁剪。像素与标签都相同的图片视为重复并跳过，同一图片出现在不同标签下会拒绝整批。整批校验通过才写入。
- 删除：可单张删除，也可勾选后批量删除，每批最多 200 张。允许删到不足训练条件，此时数据集保留但标记为「暂不可用于训练」并列出原因。
- 训练门槛：至少 20 张图片、0–9 每个数字都有样本、训练集覆盖十类、测试集非空。满足后立即重建 `train.npz` / `validation.npz`、各类别计数、训练集归一化参数和 `datasetVersion`，训练页刷新后即可选用；不满足时删除派生的 npz，训练选项显示不可用。已训练完成的模型仍记录训练当时的版本。
- 接口：`GET|POST /api/admin/datasets`、`GET|POST|DELETE /api/admin/datasets/{id}/images`（见 `docs/database-and-api-design.md`）。图片保存在 `images/train/<0–9>/` 与 `images/validation/<0–9>/`；升级前导入的旧数据集没有 `images/` 时，首次访问会从 npz 自动补建。

## 已接入的 EMNIST MNIST

从 [NIST 官方页面](https://www.nist.gov/itl/products-and-services/emnist-dataset) 获取二进制包 `gzip.zip`，将 `emnist-mnist-{train,test}-{images-idx3-ubyte,labels-idx1-ubyte}.gz` 四个文件直接放在 `model-service/data/emnist_mnist/`。保留 `.gz`，重启 Python 后可在训练页查看选项。缺任何文件时显示不可用。

`emnist.py` 校验 IDX 文件头、图像尺寸、样本数量、数据长度和标签范围。加载时转置原始图像，输出单通道 28×28 张量。归一化常量由 60,000 张本地训练图计算得到，均值约 0.17330445，标准差约 0.33172007。加载器返回官方 train/test 批次，目前仍沿用现有训练器对测试划分的使用方式。正式报告独立测试分数前，应先把选最佳轮次使用的验证集和最终测试集分开。

训练产物的模型目录携带 `datasetId`，网页模型详情显示来源。激活时 Spring Boot 将该值写入 SQLite 的 `model.dataset_id`，旧内置 MNIST 模型仍按原记录解析。

## 1. 实际扩展入口

以下路径相对项目根目录 `D:\excellent_engineer\hdr-model-system`。

| 文件 | 入口与职责 |
| --- | --- |
| `model-service/src/mnist_lenet/datasets.py` | `DATASETS`、`register_dataset(metadata, loader, default_data, split_files)`、`dataset_info()`、`dataset_catalog()`；注册描述、加载函数和本地文件 |
| `model-service/src/mnist_lenet/data.py` | 原 `ParquetMNIST`、`build_transform()`、`_build_mnist_dataloaders()`；`build_dataloaders(cfg)` 按 `data.dataset_id` 分发 |
| `model-service/src/mnist_lenet/uploaded_datasets.py` | ZIP 预检、单图标准化、版本保存和训练/验证加载 |
| `model-service/src/mnist_lenet/models.py` | `register_model(name, capabilities=...)`、`build_model()`、`model_capabilities()`、`check_compatibility(dataset, model)` |
| `model-service/configs/default.yaml` | 原默认配置，未修改；MNIST 注册的归一化和默认加载配置也从此读取 |
| `model-service/src/mnist_lenet/training_config.py` | `training_options()`、`validate_options()`、`validate_training_config()`、`to_yaml_config()`；统一约束、扁平参数与原 YAML 适配 |
| `model-service/scripts/train.py` | 保留 `--config`、`--set`、`--resume`；读取并校验配置后调用原加载器和 Trainer |
| `model-service/api/main.py` | 内置数据与模型查询、按账号过滤的 `/training/options`、供本地网关调用的 ZIP 导入 |
| `backend/src/main/java/com/hdr/backend/service/ExperimentService.java` | `trainingOptions()` 查询 Python，不维护数据集或默认值副本 |
| `backend/src/main/java/com/hdr/backend/dto/TrainingOptions.java` | 训练选项传输结构 |
| `frontend/src/api/index.js` | `getTrainingOptions()` 请求 `/api/training/options` |
| `frontend/src/views/Training.vue`、`src/utils/training-options.js` | 动态表单、兼容性与服务端约束校验 |

数据流：Vue → Vite `/api` 代理 → Spring Boot `/api/training/options` → Python `/training/options`。新增同类灰度数字数据集通常只修改 Python，Java/Vue 不应再硬编码名称。新增契约字段时才同步 DTO 和展示。

注册可用性仅检查声明的 split 文件是否存在，**不代表内容已验证**。查询不下载数据。修改注册后需重启自己启动的 Python。查询默认路径相对 model-service 根目录；CLI 自定义 cache_dir 沿用原加载器的当前工作目录语义，建议在 model-service 中运行。

## 2. 数据文件和格式

新增数据放 `model-service/data/<datasetId>/`，不覆盖 `data/mnist/` 或 `runs/lenet_mnist/`。记录来源、许可、真实版本及 train/test 划分，避免重复样本或书写者泄漏到测试集。

复用 `ParquetMNIST` 的条件：

- 两列 `image`、`label`；image 单元格为 `{'bytes': PNG字节, 'path': None}`，label 为整数。
- 图片为 PIL `L` 灰度、28×28、前景亮背景暗。`build_transform()` 只做 ToTensor 和 Normalize，不负责方向、反色或缩放。
- 标签 0–9，类别名称顺序与标签一致；检查损坏图片、空值、样本数、类别覆盖与分布。
- 均值/标准差从训练集统计并固定，测试沿用同一规则，不从测试集调参。原 MNIST 的 0.1387/0.3881 必须保留。

未来接 EMNIST Digits 需核实子集、方向（含转置/旋转）及标签定义，不能仅重命名文件。格式不同时在 `src/mnist_lenet/` 新建真实 Dataset/加载器，输出 `(image_tensor, label)`，通过测试后再注册。

## 3. 完整最小示例：custom_digits（未来模板）

准备并验证：

```text
model-service/data/custom_digits/train-00000-of-00001.parquet
model-service/data/custom_digits/test-00000-of-00001.parquet
```

新建 `model-service/src/mnist_lenet/custom_data.py`（当前没有此文件）：

```python
from pathlib import Path
from torch.utils.data import DataLoader
from .data import ParquetMNIST, build_transform, TRAIN_FILE, TEST_FILE

def build_custom_dataloaders(cfg):
    data = cfg['data']
    paths = [Path(data['cache_dir']) / name for name in (TRAIN_FILE, TEST_FILE)]
    if not all(path.is_file() for path in paths):
        raise FileNotFoundError('custom_digits train/test 文件不完整')
    transform = build_transform(data['normalize_mean'], data['normalize_std'])
    train, test = [ParquetMNIST(path, transform) for path in paths]
    workers = data.get('num_workers', 0)
    return (
        DataLoader(train, batch_size=data['batch_size'], shuffle=True,
                   num_workers=workers, pin_memory=workers > 0),
        DataLoader(test, batch_size=data.get('test_batch_size', 256), shuffle=False,
                   num_workers=workers, pin_memory=workers > 0),
    )
```

在 `datasets.py` 原 MNIST 注册后追加下例。0.5/0.5 **仅用于展示接口，必须替换为实际训练集统计值**，不能视为已测数据：

```python
from .custom_data import build_custom_dataloaders

custom_mean, custom_std = 0.5, 0.5  # 替换为实际统计值
register_dataset(
    metadata={
        'datasetId': 'custom_digits', 'name': '自建手写数字',
        'description': '填写真实来源、采集和预处理说明',
        'taskType': 'digit_classification', 'inputShape': [1, 28, 28],
        'numClasses': 10, 'classNames': [str(i) for i in range(10)],
        'datasetVersion': None,  # 无可靠版本时留空
        'normalization': {'mean': [custom_mean], 'std': [custom_std]},
        'preprocessing': {'colorMode': 'L', 'pixelRange': [0, 1], 'foreground': 'bright'},
        'supportedSplits': ['train', 'test'],
    },
    loader=build_custom_dataloaders,
    default_data={
        'cache_dir': './data/custom_digits', 'batch_size': 64,
        'test_batch_size': 256, 'num_workers': 0,
        'normalize_mean': custom_mean, 'normalize_std': custom_std,
    },
    split_files={'train': TRAIN_FILE, 'test': TEST_FILE},
)
```

split_files 相对 cache_dir，由文件存在性计算 availability，不手填可用。当前 YAML/transform 适配单通道标量 normalize_mean/std；多通道需同时扩展这些适配，不能只改 inputShape。重复 datasetId 会报错。

真实实现并测试后，重启 Python、刷新 Vue，数据集会自动出现在选项中；缺文件不可用，不兼容模型禁选。无需在 Java/Vue 添加 custom_digits。新模型也必须真实实现、注册 capabilities 并确保模块在启动时被导入。

## 4. 统一配置和原训练 CLI

统一字段：datasetId、modelType、epochs、batchSize、learningRate、optimizer、scheduler、seed、可选 experimentName 与 modelName，分别用于任务和模型展示。空名称校验时归为 None；默认值来自原 YAML。另可传可选 `baseModelId`（已登记模型标识）从该模型的最佳权重继续训练；它不写入 YAML，只用于初始化模型参数。允许跨数据集微调，但「数据集 + 架构」组合仍须通过兼容矩阵。

当前输入政策：Epoch 1–1000、Batch Size 1–4096、LR 0.000001–1、seed 0–4294967295；整数拒绝布尔值和小数。实验名允许 1–64 位字母/数字/下划线/连字符，首位字母或数字。

已有 Trainer 支持 adam/adamw/sgd 和 none/step/cosine，原 step_size=3、gamma=0.1 等默认值不变。未来加算法时同步 Trainer 实现、training_config.py 支持清单及实例化测试，仅增加名称不会实现算法。

`to_yaml_config(values)` 返回复制并适配后的字典，不写文件或训练。完成上例后，在 model-service 的已激活 Conda 终端可生成**新配置**：

```powershell
conda activate D:\miniconda3\envs\hdr-model
@'
from pathlib import Path
import yaml
from mnist_lenet.training_config import training_options, to_yaml_config
values = {**training_options()['defaults'], 'datasetId': 'custom_digits',
          'modelType': 'lenet', 'experimentName': 'lenet_custom_digits_001'}
cfg = to_yaml_config(values)
with Path('configs/custom_digits.yaml').open('x', encoding='utf-8') as f:
    yaml.safe_dump(cfg, f, allow_unicode=True)
'@ | python -
```

`x` 模式防止覆盖。未来人工决定离线训练时可用原 CLI（**会真实训练，D0 没有执行**）：

```powershell
python scripts/train.py --config configs/custom_digits.yaml
```

必须使用唯一 experimentName，确认输出 `runs/<experimentName>` 不是旧实验，不能重用 lenet_mnist。未提供实验名时适配保留基础 YAML 的名称，正式运行前必须检查。

原 `--set training.lr=... training.epochs=...` 和 `--resume ...` 保留；恢复 checkpoint 必须匹配架构、数据、预处理及状态。旧 YAML 无 dataset_id 时兼容为 mnist，新增配置必须写 data.dataset_id。CLI 按 cfg.data.cache_dir 检查本地数据，自定义完整目录不受默认目录缺失影响。原 MNIST 下载代码保留，但配置校验拒绝缺本地划分的组合；查询及本次测试不下载。

## 5. 模型兼容与权重边界

`check_compatibility()` 检查任务、通道、尺寸、类别、预处理、归一化是否合法及可用性。LeNet（`lenet`）和 Small CNN（`small_cnn`）都接收单通道 28×28 输入，输出十类 logits。本地划分文件齐全时，两种架构均可用于 MNIST 和 EMNIST MNIST。

不同数据集使用各自的归一化参数。默认识别使用内置 LeNet。切换到已训练模型后，Python 从对应实验的 `config.yaml` 读取架构和预处理参数，创建网络并加载同目录下的 `best_model.pth`。选择训练页的模型结构只设置此次训练参数。评估新架构或新数据集时，使用该组合的实际训练结果。

扩展同类模型时，在 Python 用 `register_model(..., capabilities=...)` 注册实际构造器，沿用 `num_classes` 和 `dropout` 参数。训练页根据接口返回的能力与兼容性生成选项。Small CNN 可在训练页选择，模型名称可以填 `small-cnn-emnist-v1`，识别页在训练成功后提供切换。涉及其他输入尺寸、颜色通道或类别数时，还需调整并验证推理预处理与客户端展示契约。

## 6. 实验元信息

沿用 `runs/<experimentId>/`。`api/experiments.py` 中 EXPERIMENTS 是允许读取的实验清单；新增真实完成且验证过的实验后显式登记 datasetId、展示名称、modelId，不扫描任意目录。

详情标准字段为 experimentId、datasetId、datasetVersion、modelType、trainingConfig、metrics、weightsMetadata、status；原 id/config/weights 保留兼容。新配置写 data.dataset_id，有可靠版本再写 data.dataset_version。旧 lenet_mnist 仅在读取层补 datasetId，版本为空，不改原文件。缺失历史参数保持 null，不用默认值冒充历史。

在线任务成功后自动登记实验与模型，保存在 `runs/online/train_<UUID>/`。模型详情的训练时间来自任务元信息。每个模型可以关联最佳权重、最终权重及训练检查点，识别页按当前账号选中的模型加载推理权重。

## 7. 验证与排查

先核对文件哈希，完整遍历新数据检查解码、形状、标签和类别分布。准备上例数据后可运行：

```powershell
@'
import io
from pathlib import Path
import pyarrow.parquet as pq
from PIL import Image
for split in ('train', 'test'):
    path = Path('data/custom_digits') / f'{split}-00000-of-00001.parquet'
    rows = pq.read_table(path).to_pydict()
    assert len(rows['image']) == len(rows['label']) > 0
    counts = [0] * 10
    for image, label in zip(rows['image'], rows['label']):
        assert type(label) is int and 0 <= label < 10
        counts[label] += 1
        with Image.open(io.BytesIO(image['bytes'])) as im:
            im.load()
            assert im.mode == 'L' and im.size == (28, 28)
    assert all(counts), counts
    print(split, len(rows['label']), counts)
'@ | python -
Get-FileHash data/custom_digits/*.parquet -Algorithm SHA256
```

在 `model-service/tests/` 新建 `test_custom_digits.py`（目前不存在），至少测试：注册信息、缺划分不可用且不下载、DataLoader 输出 [N,1,28,28]/标签0–9、归一化与配置一致、兼容/不兼容、重复 ID 拒绝、模型前向输出 [N,10]、API 包含新数据。小样本 fixture 放 `.runtime/tmp`，不覆盖原数据/实验；这些检查不需要训练。

当前实际回归入口：

```powershell
# model-service，已有 Conda 环境
python -m unittest discover -s tests -v
python scripts/train.py --help
# backend
.\mvnw.cmd test
# frontend
node --test tests/training-options.test.js
npm run build
```

按根 README 顺序启动 Python、Spring Boot、Vite 后：

```powershell
Invoke-RestMethod http://127.0.0.1:8000/datasets | ConvertTo-Json -Depth 10
Invoke-RestMethod http://127.0.0.1:8000/model-types | ConvertTo-Json -Depth 10
# 用自己注册的账号交互登录，不在脚本中写明文密码或 token
$credential = Get-Credential -Message '请输入本地 HDR 账号'
$body = @{username=$credential.UserName; password=$credential.GetNetworkCredential().Password} | ConvertTo-Json
$login = Invoke-RestMethod http://localhost:5173/api/auth/login -Method Post -ContentType 'application/json' -Body $body
Invoke-RestMethod http://localhost:5173/api/training/options -Headers @{Authorization="Bearer $($login.data.token)"} | ConvertTo-Json -Depth 10
# 运行原 HTTP 联调脚本前，临时传入本次 token，勿写入文件或提交
$env:HDR_API_TOKEN = $login.data.token
# 在 model-service 执行 python scripts/verify_experiment_http.py 后清理
# Remove-Item Env:HDR_API_TOKEN
```

访问 `http://localhost:5173/training` 检查新选项、兼容模型、默认值、非法输入及真实训练提交（先用1轮验证，勿覆盖旧实验）。停止自己启动的 Python 后重新加载，应显示错误，无假选项兜底。已有 `python scripts/verify_experiment_http.py` 可在三服务运行时回归 MNIST 历史与识别；脚本按实验 ID 校验原 MNIST 历史，支持新增在线模型；可用 HDR_API_BASE 指定隔离测试地址。

| 现象 | 排查 |
| --- | --- |
| 数据集不出现 | register_dataset 是否执行、模块是否导入、Python 是否重启；先看 /datasets，不改 Java/Vue 常量 |
| unavailable | default_data.cache_dir、split_files 是否指向本地文件；存在仍需检查内容 |
| 模型禁选 | compatibility.reasons，核对 CHW、任务、类别、预处理和可用性 |
| 归一化不一致 | 同步新数据 normalization 与 default_data，不改 MNIST 参数 |
| 形状/标签错误 | 核实灰度、尺寸、方向、映射；ToTensor 不修正数据语义 |
| 无法连接 Python | Conda 解释器、8000 日志、MODEL_SERVICE_URL，不添加假默认值 |
| 历史配置损坏 | scheduler 必须为包含 type 的对象，核对 JSON 长度与数值；API 受控报错，不改历史 |
| CLI 覆盖风险 | 明确唯一 experimentName，检查 runs 目标，不重用 lenet_mnist |

新增数据集或调整契约后，同步维护本指南、测试和 AI 历史。示例未在真实 custom_digits 上运行，不代表其内容或准确率已验证。
## 数字串推理边界（2026-11-17）

数字串首版通过分割后复用单数字十分类模型，不新增训练数据集或序列模型类型。新增数据集/模型时仍需满足单字符输入契约；不要将数字串推理入口当作已支持CTC训练、粘连识别或多行识别。数字串评测需要单独准备，单数字测试准确率不能替代整串准确率。

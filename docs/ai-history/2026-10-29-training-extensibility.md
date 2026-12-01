# 阶段 D0：多数据集与多模型扩展性重构

日期：2026-10-29。任务依据为用户提供的阶段 D0 完整要求。

## 目标与实施计划

在保留 MNIST + LeNet 的推理、训练 CLI 和真实历史读取的前提下，建立 Python 权威的数据集/模型能力注册、兼容性判断及统一训练配置，提供只读选项，经 Spring Boot 交给 Vue 训练页；交付可照着操作的数据集扩展指南。不开启网页训练、不下载数据、不修改已有权重和历史、不改变 Conda 或依赖、不进行 Git 提交。

开始时 `git status --short` 为空。8000、8080、5173 无监听。对 runs、data、configs 及两个 .gitignore 建立 SHA-256 基线，保存在本地可清理的 model-service/.runtime/d0-baseline.json。

1. Python 注册与配置：新增 datasets.py、training_config.py，复用 data.py 的 MNIST 加载器、models.py 的模型注册及原 YAML。先新增测试并确认缺少功能，再实现并运行 Python 完整测试；使用 CLI --help 验证参数解析，不执行训练。
2. 只读接口与页面：FastAPI 增加 /datasets、/model-types、/training/options；Spring Boot 复用 ExperimentService 的 HTTP 传输与异常机制，新增 DTO 和 /api/training/options；Vue 从接口获取默认值、范围及兼容关系。验证上游不可用不回退演示数据，前端构建通过。
3. 回归与文档：核对历史标准字段适配、真实识别、本地三服务链路和训练页面。编写 docs/guides/adding-datasets.md，更新索引与公共指南链接，结束后清理本次服务并核对哈希和端口。

设计选择：使用简单字典注册描述和加载函数，不增加插件框架；保留既有 YAML 嵌套结构，增加扁平训练参数的双向适配。训练兼容性只表示架构和数据管线匹配，不表示 MNIST 权重可用于其他数据集。旧实验通过显式登记补齐 datasetId，不推断 datasetVersion。

## 执行记录

以上三步已执行。下面记录本阶段实际修改与验证，不覆盖 2026-10-28 的旧记录。

## 重构前的问题与实现

原 Training.vue 写死 MNIST、LeNet/CNN/MLP 和 10 Epoch，但实际只实现 MNIST + LeNet，默认 YAML 为 50 Epoch。数据加载器直接使用 MNIST，模型已有构造器注册但没有可供页面读取的能力描述，Java/Vue 尚无统一训练选项查询。

- 新 datasets.py 使用简单字典登记元信息、真实 loader、default_data 和 split_files。只正式登记 MNIST；输入 [1,28,28]、十类、train/test、灰度亮前景、归一化 0.1387/0.3881 与原配置一致，版本未记录为 null。availability 检查本地文件，不下载、不假设文件内容已验证。
- data.py 保留原加载算法为 _build_mnist_dataloaders，公共 build_dataloaders 根据 dataset_id 分发。旧 YAML 没有该字段时仍按 MNIST；未登记 ID 明确报错。原加载器中的下载代码保留，但统一配置校验拒绝缺少本地划分的组合，本阶段没有触发下载。
- models.py 在原 register_model 装饰器增加可选 capabilities，仅为已实现 LeNet 登记描述；未改网络层或权重。check_compatibility 检查任务、通道、尺寸、类别、预处理、归一化有效性及可用性。返回 inferenceNote 明确架构可训练不代表现有 MNIST 权重跨数据集的效果。
- training_config.py 将原 YAML 适配为 datasetId/modelType/epochs/batchSize/learningRate/optimizer/scheduler/seed/experimentName。默认从原 YAML 读取，输入政策为 Epoch 1–1000、Batch 1–4096、LR 0.000001–1、seed 0–4294967295，优化器 adam/adamw/sgd，调度器 none/step/cosine；测试通过实例化原 Trainer 的实现核实支持清单，没有执行 fit。
- validate_training_config 校验 CLI 配置和注册归一化/类别的一致性，按实际 cfg.data.cache_dir 检查本地数据。to_yaml_config 返回复制后的配置，不保存或启动任务；原 --config/--set/--resume 保留，增加可测试的 parse_args(argv=None)。没有重写 Trainer 或修改训练算法。
- api/experiments.py 仅在读取层新增标准 experimentId、datasetId、datasetVersion、modelType、trainingConfig、weightsMetadata，保留旧字段。lenet_mnist 的 datasetId 来自显式登记，版本和缺失历史参数为 null；不修改 config.yaml/history/checkpoint。训练 CLI 的原 seed/scheduler 缺省值只在 CLI 校验时补齐，不冒充历史值。

## 接口与前端

| 层 | 新增或调整 |
| --- | --- |
| Python | GET /datasets、/model-types、/training/options，包含真实注册项、兼容关系、默认参数、约束、优化器、调度器，onlineTrainingAvailable=false |
| Python 历史 | 原 /experiments 和详情增加标准元信息别名，旧字段与全部指标保留 |
| Spring Boot | GET /api/training/options，经 ExperimentService 查询 Python，使用新 TrainingOptions DTO 和现有 code/message/demo/data，成功 demo=false |
| Spring Boot 历史 | ExperimentData.Task 增加标准元信息传输字段，现有历史和模型接口保留 |
| Vue | getTrainingOptions 封装 API，Training.vue 动态显示数据集、模型、真实默认值和约束；新增 optimizer/scheduler/seed/可选实验名，展示输入、类别、归一化和组合能力 |

Java 不维护第二份数据集名称或默认配置，复用现有 HTTP/1.1、连接/读取超时和错误处理。Python 离线 503，超时及上游错误沿用原机制，无演示回退。Vue 的 compatibleModels/validateTrainingParams 用 API 约束限制组合和输入；加载、空数据、错误及重试复用 RemoteState/useRemote。启动训练始终禁用，校验通过也明确未创建或启动任务。

## 主要文件与依赖

新增：

- model-service/src/mnist_lenet/datasets.py、training_config.py
- model-service/tests/test_training_options.py
- backend/src/main/java/com/hdr/backend/dto/TrainingOptions.java
- frontend/src/utils/training-options.js、frontend/tests/training-options.test.js
- docs/guides/adding-datasets.md、本记录

修改：

- model-service/src/mnist_lenet/data.py、models.py、scripts/train.py
- model-service/api/main.py、experiments.py
- backend/src/main/java/com/hdr/backend/controller/ManagementController.java
- backend/src/main/java/com/hdr/backend/service/ExperimentService.java、dto/ExperimentData.java
- backend/src/test/java/com/hdr/backend/ExperimentApiTests.java
- frontend/src/views/Training.vue、src/api/index.js
- docs/ai-history/README.md、根 README.md、AGENTS.md

无新增 Python/npm/Maven 依赖；没有改动 pyproject.toml、package.json、锁文件、pom.xml 或 .gitignore，没有安装、删除、重建或升级 Conda。根 README 只增加公共训练选项状态和指南链接；AGENTS 只追加新增数据集/契约需同步指南与测试的规则。

## 实际构建、测试与联调

使用已有 D:\miniconda3\envs\hdr-model\python.exe、Java 21、项目内已有 Maven 缓存，未执行训练或全量 MNIST 重新评估。

```powershell
# model-service，实际使用上述 Conda 解释器
python -m unittest discover -s tests -v
python scripts/train.py --help
# backend，验证环境使用项目内缓存
$env:MAVEN_USER_HOME = "$PWD\target\local-maven"
.\mvnw.cmd -o -B -ntp '-Dmaven.repo.local=target/local-maven/repository' '-DargLine=-Djdk.net.unixdomain.tmpdir=.' test
# frontend
node --test tests/training-options.test.js
npm run build
# 三个服务运行时，model-service
python scripts/verify_experiment_http.py
```

| 检查 | 实际结果 |
| --- | --- |
| Python 完整测试（最终修复后） | 32 项，31 通过、1 跳过，0 failures/errors；原推理/API/历史回归全部通过 |
| 跳过原因 | 既有符号链接逃逸用例因 Windows 不允许创建测试符号链接而跳过，没有修改系统权限 |
| 训练选项测试 | 元信息、兼容/不兼容、参数边界、空实验名、未知组合、缺数据不可用、CLI 自定义路径/参数解析、实际 optimizer/scheduler 构建均通过 |
| 可复用注册入口 | 仅在临时测试作用域登记 test_digits，验证 API/配置/loader 分发和重复 ID 拒绝；没有加入生产注册或训练新数据集 |
| Java 编译和完整测试 | BUILD SUCCESS，12 项全部通过；含受控上游自定义名称/7 Epoch 的透传、上游错误及离线无假默认值，原预测与历史回归通过 |
| 前端 | 2 项 Node 测试通过；npm run build 成功，仍有原大于 500 kB 包体积提示 |
| CLI | train.py --help 正常退出并保留 --config/--set/--resume；没有执行 main 的训练流程 |
| 三服务选项一致性 | 经 http://127.0.0.1:5173/api/training/options 获得的 data 与 Python /training/options 完全相等，demo=false；MNIST + LeNet，50/64/0.001/adam/none/42 |
| 原真实历史与识别链路 | 原脚本逐项核对全部 50 Epoch 的五类指标一致，1 模型、4 权重，最佳 Test 99.13/Epoch22；真实样本 7 经 Vite→Java→Python 预测为 7 |
| 浏览器 | 训练页动态显示 MNIST/LeNet 和 50 Epoch 等默认值、仅有 LeNet 选项；合法校验提示未创建任务，../invalid 实验名被阻止，启动按钮禁用 |
| Python 离线 | 停止本次 Python 后完整链路返回 HTTP503、demo=false、data=null；浏览器刷新明确报无法连接 Python，隐藏表单并提供重试，不出现演示选项 |
| 浏览器日志 | 检查未见意外 JavaScript error/warn；离线请求失败属于有意故障验证，不作为成功请求 |
| 指南检查 | 4 个 Python 示例代码块通过 ast.parse，仅语法检查；custom_digits 示例未在真实数据上执行 |
| 文件完整性 | 13 项基线（11 个 runs/data/configs 文件及两个 .gitignore）SHA-256 全部一致 |

本阶段真实历史仍是原已保存数据，不是新的训练结果；数字 7 验证只是链路回归，不能作为自然手写准确率评估。Vue 的空列表和慢加载分支已实现，本轮没有在浏览器注入空注册表或延迟响应；参数单元测试覆盖无选项时不能通过校验。

## 遇到的问题与修复

先运行新测试确认缺少查询接口/注册模块/标准字段，Java 新接口未实现，前端缺少校验模块，然后实现并重跑。首次受限环境 FastAPI TestClient 停滞，通过原测试会话中断，改用允许本机线程/套接字访问的测试执行后完成；中断尝试没有算通过。既有 Matplotlib/Pyparsing 发出弃用警告，未因此升级用户环境。

独立只读审查发现三个边界问题，先补测试复现再修复：

1. CLI 错用默认目录可用性：dataset_info 支持传入实际 cache_dir，CLI 校验使用配置路径，API 查询仍使用注册默认路径。
2. 可选空实验名不一致：Python 将空字符串归为 None，与网页一致。
3. 损坏 scheduler 字符串导致 AttributeError：读取层明确要求对象并抛 ValueError，走原受控 503。历史缺少 seed/scheduler 时保持 null。

最终完整 Python 测试在这些修复后重新运行通过。三服务浏览器/HTTP 联调在最终边界修复前完成；修复后通过 TestClient 回归原 API/真实推理和新增边界，没有为不变的正常路径重新启动常驻服务。

## 进程记录与清理

启动前及各自启动时确认目标端口空闲，使用原会话启动并记录 PID、创建时间、命令及全部子进程，快照共 10 个本次进程：

| 服务 | 会话 | 包装 PID | 监听 PID | 启动命令 |
| --- | --- | --- | --- | --- |
| Python | 11927 | 2416 | 18504 | 已有 Conda python.exe api/main.py |
| Java | 75762 | 17384 | 4684 | Maven spring-boot:run，已有缓存与 Java 临时路径参数 |
| Vite | 40428 | 812 | 16376 | npm run dev -- --host 127.0.0.1 --strictPort |

Python 先通过原会话 Ctrl+C 关闭以验证离线，再通过各自原会话关闭 Java/Vite。对照 PID、UTC 创建时间、启动命令确认快照进程全部退出，无需强制结束进程；没有停止用户程序。最终 remainingOwned=[]、listeners=[]，8000/8080/5173 均无监听。

证据为项目内可清理产物：model-service/.runtime/d0-baseline.json、d0-python-red.log、d0-python-red2.log、d0-review-red.log、d0-python-tests.log、d0-options-http.json、d0-history-prediction-http.log、d0-options-offline.json、d0-processes.json、d0-cleanup.json、d0-integrity.json；backend/target/d0-java-red.log、d0-java-tests.log 和 surefire-reports；frontend/node_modules/.cache/d0-build.log。原 verify_experiment_http.py 仍使用其 stage-c 命名的本地结果 JSON，本次完整输出另保留在 d0-history-prediction-http.log，以免混淆验证时间。

## 开发指南与后续边界

[新增数据集指南](../guides/adding-datasets.md) 使用中文解释真实入口，提供未来 custom_digits 的加载器、注册、配置生成、数据完整性检查、测试与下拉显示验证步骤，并明确示例尚未实现。后续新增同类数据主要修改 Python 的新 loader、datasets.py 注册、独立配置及测试；模型能力和实验读取分别由 models.py、api/experiments.py 扩展。不应在 Java/Vue 复制数据集常量。

当前仍无网页训练、在线任务调度、进度实时推送、动态模型切换、模型上传、数据库和真实用户权限；不宣称 EMNIST 已接入。建议下一阶段先确定训练任务状态/唯一实验目录和失败恢复契约，再实现任务持久化、受控后台执行及进度查询；保留当前只读选项为单一来源。跨数据集推理效果需另建验收集独立评估。

## 2026-11-18 追加：EMNIST MNIST 加载与模型来源

- 使用用户已准备的四个 `emnist-mnist-*.gz` 文件，从 `model-service/data/emnist_mnist/` 读取官方 60,000 张训练图和 10,000 张测试图。校验 IDX 文件头、尺寸、数量、数据长度及标签。转置像素方向后使用现有归一化流程。以本地训练图计算像素均值 0.1733044530312125、标准差 0.33172007440425666。
- 注册 `emnist_mnist` 并复用现有训练选项及 LeNet 兼容性校验。缺少本地文件时显示不可用。未新增依赖或下载数据。
- Python 模型目录和 Java 模型 DTO 传递真实 `datasetId`。模型详情显示训练来源。激活非内置模型时在 SQLite 保存来源，再次激活可修正该模型旧登记。缺失来源时拒绝激活。内置 MNIST 保留原登记。
- Python 43 项中 42 通过、1 跳过。新增用例使用本地文件读取两套划分并检查批次形状，拒绝错误 IDX 文件头和长度。前端 13 项既有测试通过，生产构建成功。未执行 EMNIST 正式训练或发布 EMNIST 准确率。
- Java 全套 53 项通过，验证模型目录标识传到 API 并在激活时写入 SQLite。首次全量测试受旧统计测试库残留数据影响，将原测试库保留在 `backend/target/` 并生成新测试库后通过。日志位于 `backend/target/emnist-integration-final.log` 和 `model-service/.runtime/emnist-integration-tests.log`。没有启动常驻服务。未进行网页实际提交训练及两端切换新权重的人工验收。

## 2026-11-19 追加：注册 Small CNN 并接入训练选项与推理

- 在 `models.py` 注册 `small_cnn`，采用 16、32、64 通道的三层卷积和两个池化层，保持 `1×28×28` 输入、十类 logits 输出及 `num_classes`、`dropout` 构造参数。沿用现有训练选项和按 `config.yaml` 加载权重的推理链路。
- 两项回归用例先确认架构缺失，再验证训练选项、MNIST 和 EMNIST MNIST 配置、反向传播和存档权重恢复。用临时 EMNIST 配置和未训练权重实测 FastAPI 模型目录、就绪检查和预测，结果包含选定模型 ID 和十项概率。
- Python 46 项通过、1 项因 Windows 符号链接权限跳过。前端 14 项通过，Vite 构建成功并保留产物大小提示。未启动常驻服务，未执行 Small CNN 网页一轮训练、正式训练或准确率对比。

## 2026-11-27 追加：网页上传自定义数字数据集

- PC 训练向导第一步添加 ZIP 模板下载、预检和确认导入。预检显示 0–9 的有效样本数、各类缩略图、重复数及实际划分。确认后刷新选项并选中该数据集。上传数据集在训练监控显示验证指标，监控跳转会等在线任务列表返回后再决定是否回退到历史实验。
- Spring Boot 依据登录账号代理预检、导入和查询。Python 校验 ZIP 容量、目录结构、图像解码和解码资源上限；处理后的相同图像去重，标签冲突时拒绝。每类至少两张有效图片，固定随机种子按类别约 80/20 划分，归一化统计仅从训练集计算。
- Python 在 `model-service/.runtime/uploaded-datasets/` 保存处理后的训练、验证样本和版本，并在训练列表和提交时检查账号归属。训练配置及实验详情记录数据集 ID 和版本。保存使用同盘暂存目录后原子发布，同账号以同名称重试相同内容复用同一 ID。
- 前端 31 项测试、类型检查和生产构建通过，Vite 仍有既有产物大小提示。隔离目录中的 Java 全量测试 63 项通过，新增 5 项网关用例；首次全量运行有一项统计测试受旧测试库累计记录影响。Python 56 项中 55 项通过，1 项既有 Windows 符号链接用例跳过。
- 在 Chrome、Vite、Spring Boot、Python 实际联调中，从本地 MNIST 取每类 5 张图片生成 ZIP。网页预检 40 张训练图、10 张验证图，确认导入后直接提交 1 个 Epoch，任务状态为成功并生成权重。另验证未登录和缺类包会被拒绝、其他账号看不到且无法提交使用该数据集、Python 重启后导入项仍可选择。联调使用隔离数据库和训练目录，测试进程和端口已关闭。证据位于 `backend/target/dataset-upload-e2e-4ww3cw99/`。
- 未新增依赖。首版仅接收按类别分目录的 PNG/JPEG ZIP。网页展示验证结果，未评估独立测试集成绩。操作步骤和格式见[新增数据集指南](../guides/adding-datasets.md)。

## 2026-11-30 追加：自定义数据集改存 0–9 图片目录并提供管理员管理页

- 目标：让上传后的数据集可以继续扩展。左侧「管理 → 自定义数据集」只对管理员出现，只列网页导入的数据集；列表给出名称、训练/测试数量、图片总数、更新时间与「详情」。详情在页面内展开：训练集 / 测试集两块口径磁贴切换，下方是文件管理式网格，每张图标注 `label: {数字}`，支持单张与批量添加、删除。
- 存储改为图片目录优先：`uploaded-datasets/custom_<id>/images/<train|validation>/<0–9>/<sha256前16位>.png`，`train.npz` / `validation.npz` 变为派生缓存。ZIP 导入时同步写出图片目录；升级前只有 npz 的旧数据集，首次访问时由 npz 补建 `images/`。增删图片后统一重建两份 npz、类别计数、训练集归一化参数与 `datasetVersion`，写入使用临时文件后 `os.replace` 原子替换。
- 规则：单张 ≤ 2 MiB、单次 ≤ 20 张、单数据集 ≤ 4000 张；沿用导入时的裁切、灰度、居中与 EXIF 转置；同标签同像素跳过并计为重复，同图不同标签拒绝整批；每类在每个划分至少保留 1 张，删除最后一类返回 400。图片名即像素哈希，避免重名。
- 接口：Python 新增 `GET /admin/datasets`、`GET|POST|DELETE /admin/datasets/{id}/images`（`split=train|test`，`page`/`size`/`label` 分页与筛选，缩略图以 base64 返回，无需额外的图片鉴权地址）。Java 新增 `DatasetAdminController`/`DatasetAdminService`，仅 ADMIN，代理前校验 ID、划分、分页、标签、文件类型与大小。`spring.servlet.multipart.max-request-size` 由 11 MB 调整为 20 MB 以容纳批量图片，单文件上限仍为 10 MB，各接口自行限制实际大小。
- 前端：新增 `views/Datasets.vue`、`utils/dataset-admin.js` 与 4 个 API 函数；导航项用 `adminOnly` 统一过滤（用户管理也改用它），路由 meta 与守卫提示随之通用化；`AppIcon` 增加 `dataset` 图标。上传通过隐藏的多选文件输入提交，删除提供单张与勾选批量两种入口，均需确认；测试集标签对应导入时的验证划分，帮助浮层说明这一点。
- 验证：Python 全量 61 项通过（1 项既有 Windows 符号链接用例跳过），新增 `test_dataset_admin.py` 5 项覆盖目录分页、单/批增删、重复与冲突、非法查询、旧数据集补建；Java 全量 68 项通过，新增 `DatasetAdminApiTests` 5 项覆盖管理员列表、分页代理、参数前置校验、批量上传与删除、上游错误透传；前端 13 个测试文件 33 项通过（新增 `dataset-admin.test.js` 2 项），Vite 生产构建成功并保留既有产物体积提示。另修复 `StatisticsApiTests` 复用持久测试库导致的累计计数失败：每个用例前清空 `recognition_record`。
- 联调：用隔离数据库、隔离数据集目录启动 Python、Spring Boot、Vite，导入 10 类各 4 张的 ZIP（训练 30 / 测试 10）。经真实接口完成列表、分页（`size=3`）、上传 2 张（训练 31→32）、删除 1 张（回到 31）、普通用户 403；界面在 1440×1000 与 390×844 下截图核对列表、磁贴、网格、全选与确认弹窗，普通账号被重定向到 `/dashboard` 且导航不显示该项。结束后停止本次启动的 4 个进程（PID 31452/13868/14964/13660），端口 8000/8080/5173/9222 已释放，临时目录已删除。
- 边界：测试集即导入时 80/20 的验证划分，未提供重新划分；不支持修改已有图片的标签（需删除后按新标签重新上传），也不支持重命名数据集或调整归属；删除最后一类会被拒绝，因此训练始终满足十类齐全。仅管理员可访问，Python 管理接口仍假定运行在本地受信任环境。
- 更正（2026-11-30 同日后续调整）：本节中的“删除最后一类返回 400”“只列网页导入的数据集”“每类至少 2 张才能导入”已由下一节的规则取代——导入门槛改为 20 张/每类至少 1 张，支持 train/test 显式划分与空数据集创建，删除允许删到不可训练状态。

## 2026-11-30 追加：导入支持 train/test 划分、20 张门槛、空数据集创建与共享数据集

- 导入格式扩展为两种：顶层 `0–9`（系统按每类约 8/2 自动划分，只有一张的类别留在训练集），或顶层 `train/` 与 `test/` 下再分 `0–9`（显式划分原样保留，两者必须同时存在，不能混用）。两种都允许再套一层外层文件夹。
- 导入门槛改为：去重后至少 20 张有效图片、0–9 每个数字至少 1 张、训练集覆盖十类、测试集非空；同一张图不能同时出现在训练集和测试集。预检与确认使用同一套校验，返回 `splitMode`（auto/explicit）。
- 自定义数据集改为共享资源：管理员负责导入、新建与增删图片，所有登录账号都能在训练页选用它训练或微调。Python 的 `dataset_entry`/`dataset_catalog` 不再按 owner 过滤；`/api/training/options` 返回 `splitMode`、`trainable`、`reasons`，不可训练的数据集 `availability=unavailable` 并附带第一条原因，训练页禁用并显示原因。
- 「管理 → 自定义数据集」新增「新建数据集」：无需导入即可创建空数据集（名称唯一，初始不可训练），在详情里逐张或批量添加图片。删除不再因“最后一类”被拒绝，允许删到不足训练条件；每次增删后重新计算可训练性，满足条件才重建 npz，否则删除派生的 npz 并在列表和详情里显示原因。
- 权限收紧：`POST /api/training/datasets` 仅 ADMIN（普通用户 403），新建与图片增删沿用仅 ADMIN；训练页对普通用户隐藏导入入口并显示“由管理员维护”的提示，数据集仍可直接选用。
- 前端：列表新增训练状态列（可训练 / 具体原因，缺数据用赭黄点），详情新增可训练性提示与划分方式，工具栏新增「新建数据集」对话框；训练页数据集下拉在自定义项后追加第一条不可用原因。
- 测试数据：新增 `docs/demo-data/`，内含可复现生成脚本与三个 ZIP（显式 80 张=训练 60/测试 20、扁平 40 张=自动 30/10、最小 20 张=10/10）。图片用 Segoe Print 随机缩放倾斜合成，README 注明仅用于演示测试、不代表真实手写或准确率。
- 验证：Python 全量 65 项通过（1 项既有符号链接跳过），新增显式划分、20 张门槛/缺类、自动划分单张归训练集与空数据集创建等用例；Java 全量 70 项通过，新增 `DatasetAdminApiTests.createsEmptyDatasetsWithTheAuthenticatedOwner` 与 `TrainingDatasetApiTests.rejectsImportsFromOrdinaryUsers`，并在选项契约中补 `splitMode/trainable/reasons`；前端 33 项与生产构建通过。
- 端到端：隔离端口启动 Python（18000）、Spring Boot（18080）与 Vite（5174），未触碰用户已在运行的 8000/8080。管理员创建空数据集、普通用户创建与导入均 403；管理员导入演示 ZIP 后训练 60/测试 20；普通用户提交 1 个 Epoch 训练成功（SUCCEEDED），再用内置 LeNet 权重在最小数据集上微调 1 个 Epoch 成功，证明自定义数据集可用于训练与微调。截图核对列表状态、创建对话框，以及普通用户训练页无导入入口。结束后停止本次 4 个进程（PID 6552/20652/4456/9572），临时目录与临时 Vite 配置已删除。
- 边界：显式划分不重新洗牌；测试集只要求非空，不强制十类齐全；创建者仅作为记录，不再限制使用范围；不支持修改图片标签、重命名数据集或恢复已删除图片。自定义训练目录（`HDR_TRAINING_ROOT`）下的历史模型在“基于已有模型微调”中仍由默认 `runs/` 解析，这是既有行为，本次未改动。

## 2026-11-30 追加：图片统一为 28×28 灰度 PNG、数据集详情独立成页、演示数据重建

- 数据集图片规格收紧为固定的 **28×28 像素、8 位灰度 PNG、黑底白字、单帧**。导入与单张上传都不再裁切或缩放；白底黑字按像素取补自动反色（无损），RGB/RGBA/调色板、JPEG 和其他尺寸一律拒绝并给出具体原因。ZIP 只接受 `.png`，每个文件独立校验，整批失败则不写入。本节取代此前“导入时统一裁切为 28×28”“PNG/JPEG 均可”的描述。
- 校验集中在 `uploaded_datasets.dataset_pixels()`：尺寸、模式、单帧、空白检查；导入与 `add_images` 共用，存储的 PNG 与源文件逐像素一致。
- 「管理 → 自定义数据集」的详情改为独立路由 `/datasets/:datasetId`（`views/DatasetDetail.vue`，`adminOnly`）：页头有「返回数据集列表」（有历史时回退，否则回列表），列表页只保留列表、新建与状态列。详情页新增「图片格式要求」面板，列出尺寸/格式/内容规则并提供可下载的 28×28 示例 PNG。
- Java 批量上传的 Content-Type 收紧为仅 `image/png`；前端文件输入只接受 `image/png`，导入对话框与帮助浮层同步写明规格；新增 `frontend/public/digit-28x28-sample.png` 作为格式示例。
- 演示数据用脚本重新生成为 28×28 灰度 PNG（数量与划分不变：80/40/20），生成器会跳过重复像素以保证每个文件唯一；README 更新规格说明。
- 验证：Python 全量 65 项通过（1 项既有符号链接跳过），新增“拒绝 JPEG / 29×29 / RGB”“白底反色后可导入”与 28×28 测试夹具；Java 全量 70 项通过，新增 JPEG 上传 400 的断言；前端 34 项通过（新增划分/状态文案用例），Vite 构建成功。隔离环境（Python 18000、Spring 18080、Vite 5174）实测：列表 `/datasets` → 详情 `/datasets/custom_…`（60 张训练图、格式面板存在）→「返回数据集列表」回到 `/datasets`；结束后停止 4 个进程并清理临时目录与临时配置。
- 边界：严格 28×28 意味着用户需先自行把图片处理到该规格；系统只做白底反色，不做裁切、居中或缩放。已有数据集本来就是 28×28 PNG，无需迁移。

## 2026-11-30 追加：详情页压缩为单屏布局、格式说明改为弹窗、手写笔迹变细

- 数据集详情页重排（`views/DatasetDetail.vue`）：概况压成两行（名称/ID/状态/划分 + 训练/测试/总数/更新时间），未满足训练条件时只在第二行显示“查看原因”，点击弹出条件与原因清单；“图片格式要求”面板改为工具栏「格式说明」按钮 + 弹窗（规格、示例图、下载链接）；训练/测试切换由大磁贴改为同一行内的紧凑标签，图片工具条与切换同排。
- 分页从每页 60 张改为 30 张，网格与分页压缩后详情页在 1440×945 下不再出现页面滚动条（实测 `scrollHeight == innerHeight`），特殊说明全部收进弹窗。
- 数字识别画布笔迹宽度从 18 调整为 12，橡皮擦按 2.2 倍比例从 40 调整为 26（沿用“同一支笔”的规则）。
- 「管理 → 自定义数据集」列表新增「导入 ZIP」：复用训练页的导入弹窗（预检 → 确认导入），导入成功后刷新列表并进入新数据集详情页。`TrainingDatasetImport` 的 `selectDataset` 回调改为可选，训练页原有的“刷新选项并选中”行为不变。
- 验证：Vite 构建成功；隔离环境（Python 18000、Spring 18080、Vite 5174）打开详情页确认 30 张/页、无页面滚动、格式弹窗可打开；另从管理页驱动完整导入流程（预检 60/20，确认后跳转到 `/datasets/custom_…`，详情页 30 张），截图核对后停止本次 4 个进程并清理临时目录。未修改后端与数据库契约。

## 2026-12-01 追加｜发布清单、样本池与本地彩排

- 自定义数据集改为统一样本池。管理员按 0–9 目录导入、追加和删除 28×28 灰度 PNG。有效且去重后有 11 张即可使用，允许缺类。原先已入库的划分合并读取，新 ZIP 使用统一目录；旧样本文件继续保留。Spring Boot 传递总数、策略选项和任务策略。
- 内置数据集保留固定划分。自定义训练按种子选择 8:2（默认）、7:3 或 5 折交叉验证。交叉验证的折外指标按样本数汇总，再全量重训发布 `final_model.pth`；保留每折指标与日志。交叉验证可取消，暂停、恢复、快照不可用。用于效果报告时须另准备独立测试集。
- Java 全量 76 项通过；前端 40 项通过，Vite 构建成功并提示构建块大于 500 kB；Python 执行 67 项，66 项通过，1 项因 Windows 符号链接权限跳过。未新增运行依赖。
- 隔离端口从空 SQLite 启动 Vite、Spring Boot、FastAPI。真实测试覆盖初始管理员、普通用户注册登录、识别与历史、统计、ZIP 预检与导入。16 张、8 类的合成演示包成功，10 张返回 400，三种 1 Epoch 训练均生成有效权重。取消任务返回并进入取消终态。SQLite 快照完整性检查通过，用快照副本重新启动后能够登录并读到同一条识别记录。
- CPU 基准模型的 MNIST 测试集准确率为 99.13%（9,913/10,000）。完整识别 HTTP 链路以单张图片执行 5 轮，每轮 10 并发，50/50 成功，P50 313.17 ms、P95 569.04 ms。实测非法上传拒绝、训练提交/暂停/取消、监控资源渲染。PC CLI-04 在 Chromium 中通过受控接口状态覆盖 12 页、保存 45 张截图；另用真实演示库验证来源筛选、清除筛选、统计 CSV 与训练日志下载。
- 原开发库保持原样。另做一致性快照与演示副本，副本保留管理员、一个普通用户、55 条识别记录与 5 个模型条目，模型和实验文件保留。演示合成图位于 `demo-data/handwritten-digits-demo-16.zip`。更新需求、设计、测试大纲、测试报告与用户说明书，另见[部署说明书](../../手写数字识别系统-部署说明书.docx)。
- 本轮未做 Android 回归、运行态 ETA 数值、低置信度界面复现、生产压测、外部服务器验证或二进制回退。工作区无现成发布 JAR，离线打包插件依赖也不齐。彩排使用编译后的类，实测 SQLite 回退。本次启动的服务已关闭。

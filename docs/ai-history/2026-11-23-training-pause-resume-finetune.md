# 在线训练：暂停、断点恢复与基于已有模型的微调

- 日期：2026-11-23
- 范围：`model-service/`（FastAPI + PyTorch 训练管理器）、`backend/`（Spring Boot 训练接口）、`frontend/`（训练向导与训练监控）
- 相关文档：`docs/database-and-api-design.md`、`docs/guides/adding-datasets.md`

## 1. 任务目标

此前在线训练只支持「启动」和「取消」。用户要求补充两项能力：

1. **暂停训练**与**断点恢复**：暂停后从最后完成的权重继续训练，而不是重新开始；
2. **微调**：启动训练时不只从零训练，还可以选择某个已登记模型，在其权重基础上继续训练。

## 2. 实际修改内容

### 2.1 Python 模型服务

- `src/mnist_lenet/trainer.py`
  - 新增 `TrainingPaused` 异常；`fit(..., pause_requested=None)` 在每个 Epoch 的 `last.pth`、`best.pth`、history 落盘并上报之后检查暂停，随后抛出；最后一个 Epoch 不再暂停（避免无可恢复内容）。
  - 已有的 `resume_from` 逻辑继续使用：从 checkpoint 恢复模型、优化器、调度器、`epoch+1`、`best_acc` 与 history。
- `api/training_jobs.py`
  - 新增 `TrainingControl`：仍可像原来一样作为 `stop()` 调用（保持既有 runner 签名兼容），同时携带 `pause_requested()`、`resume_from` 与 `init_weights`。
  - 状态机加入 `PAUSING`、`PAUSED`；`pause()` 要求 RUNNING，`resume()` 要求 PAUSED、存在 `checkpoints/last.pth` 且没有其他任务在跑；暂停中的任务可被直接取消。
  - 启动恢复：服务重启后，仍有断点的活动任务转为 PAUSED（可恢复），没有断点的仍标记 FAILED。
  - `create()` 接受可选 `baseModelId`：通过 `ExperimentRepository.model_weights()` 解析最佳权重（best → final → checkpoint_best），校验模型与数据集一致，保存 `baseModel` 元信息；runner 在开始前把权重加载进新模型，优化器与学习率仍按本次配置初始化。
  - `run(resume=True)` 从 `checkpoints/last.pth` 继续；`run()` 捕获 `TrainingPaused` 写入 PAUSED 与 `pausedAt`。
- `api/experiments.py`：新增 `ExperimentRepository.model_weights()`（按已登记模型解析权重路径并校验目录边界）。
- `api/main.py`：新增 `POST /training/jobs/{id}/pause`、`POST /training/jobs/{id}/resume`。

### 2.2 Java 后端

- `TrainingData`：`Parameters` 增加 `baseModelId`；`Job` 增加 `pausedAt` 与 `baseModel`。
- `TrainingService`：注入 `ExperimentService`，提交时若带 `baseModelId` 则按当前用户可见模型校验（不可见/不存在 400）；新增 `pause()`、`resume()`。
- `TrainingController`：新增 `/{id}/pause`、`/{id}/resume`。

### 2.3 前端

- `api/index.js`：新增 `pauseTrainingJob`、`resumeTrainingJob`。
- `views/Training.vue`：第一步新增「训练起点」——从零开始 / 基于已有模型微调；微调时从 `api.models()` 选择带权重的模型，显示准确率与「在用」，校验数据集一致性与架构一致性，并把 `baseModelId` 随参数提交；确认页展示训练起点。
- `views/Monitor.vue`：状态与按钮按 RUNNING / PAUSING / PAUSED 切换；提供「暂停训练」「暂停中…」「恢复训练」「取消训练」；暂停中的 Epoch 格带用赭黄显示下一格；详情增加「训练起点」「暂停于」；暂停任务的取消有专门确认文案。
- `assets/main.css`：Epoch 格带新增 `paused` 状态。

## 3. 实际测试与结果

- Python：`python -m unittest discover -s tests -v`，**50 项通过、1 项跳过**（含新增 3 项：暂停→恢复续训且保留 2 轮、微调加载基础权重与数据集不一致拒绝、重启后保留断点可恢复并可直接取消）。
- Java：`.\mvnw.cmd test`，**54 项通过**（清掉 `backend/target/statistics-tests.db` 中上一次运行残留的测试数据后；该文件是构建产物）。
- 前端：`npm run build` 通过；`node --test tests/*.test.js` 14 项通过。
- 隔离截图（模拟接口 + 独立 Vite + 无头 Edge）：训练向导「基于已有模型微调」选中态、训练监控「运行中（暂停按钮）」「已暂停（恢复按钮 + 赭黄断点格）」三张，核对按钮、字段、格带与图例。
- 未执行：真实服务的完整端到端暂停/恢复（需要一次耗时数分钟的真实训练）；真实前端登录态点击验证。

## 4. 遗留问题

- 暂停粒度是 Epoch 边界：点击暂停后要等当前 Epoch 结束，界面显示「暂停中」；不中断 batch。
- 微调目前只校验数据集与架构字符串；未来新增架构或数据集时，应把权重形状/类别数校验补到注册表。
- 微调使用新的优化器状态（非严格「继续训练」语义）；需要精确续训时应使用同一任务的暂停/恢复。
- `backend/target/statistics-tests.db` 的测试数据不复位，直接重跑后端测试可能因累积记录失败；这是既有测试隔离问题，本轮只清理了构建产物，未改测试。

## 5. 同日修复：基础模型 ID 误报与微调界面

用户实际提交「EMNIST + LeNet、模型名 `lenet-emnist-testpause`」时弹出「基础模型 ID 不合法」，并指出微调时不应再选模型架构；随后进一步说明：**数据集与模型架构不应绑定，微调的目的正是例如在 `lenet-mnist` 权重上继续训练 EMNIST 数据集**。

### 5.1 原因

两个独立问题：

1. 普通前端始终发送 `baseModelId`；从零开始时该值为空串。Java `TrainingService.create` 只判断了 `base != null`，把空串当成非法 ID 返回 400。Python 端本就把空值归为 None，所以问题只在 Java 侧。
2. `ExperimentRepository.model_weights()` 与 `JobManager` 的 ID 正则都写成 `model-[A-Za-z0-9_-]{1,74}`，只接受在线模型 ID；历史模型 ID（如 `lenet-mnist-001`、EMNIST 历史模型）会被拒绝，报「基础模型 ID 格式不合法」。

另外，第一版实现把「基础模型的数据集」和「本次训练数据集」强制相等，这恰好排除了跨数据集迁移，属于对需求的误读。

### 5.2 修改

- Java：`baseModelId` 为空白字符串时视为未提供；非字符串才报 400。
- Python：两处正则改为 `[A-Za-z0-9][A-Za-z0-9_-]{0,74}`，存在性仍由注册表判断；删除「基础模型数据集必须等于训练数据集」的 400 校验，跨数据集微调只受（数据集, 架构）兼容矩阵约束；`baseModel.datasetId` 仍随任务记录，供界面展示来源。
- 前端：仅微调时发送 `baseModelId`；新增 `utils/training-start.js`，由基础模型解析架构，并用 `compatibility` 校验「当前数据集 + 该架构」；基础模型列表不再按数据集过滤，下拉项标注「来自 <数据集>」。
- 训练向导第一步改为「先选训练起点」：数据集始终可选择；微调时不再显示模型结构下拉，改为选基础模型，架构/来源数据集/历史最佳作为只读派生信息。步骤标题改为「数据与模型」。
- 监控详情「训练起点」同时显示基础模型的来源数据集。

### 5.3 验证

- 直接调用解析器：`lenet-mnist-001` 与 `model-train_4b8…`（EMNIST 模型）都解析到 `best_model.pth`。
- Java `TrainingJobApiTests` 新增 1 项：空 `baseModelId` 返回 202、可见模型 202、不可见模型 400；3 项全部通过。
- Python 训练任务测试：空 `baseModelId` 创建分支、`datasetId=emnist_mnist` + `baseModelId`（来源 mnist）的跨数据集创建均通过；8 项通过。
- 前端 `tests/training-start.test.js` 5 项（含 MNIST→EMNIST 跨数据集、数据集/架构不兼容），合计 19 项通过；构建通过。
- 隔离截图：微调选中 LeNet-MNIST 后把数据集切到 EMNIST Digits，界面保持该基础模型并显示「来自 mnist」、架构 lenet，不出现模型结构下拉。

### 5.4 说明

- 跨数据集微调要求两者的类别数与输入形状能复用同一架构（MNIST 与 EMNIST Digits 都是 28×28、10 类）；若权重形状不匹配，任务会在加载权重时以明确错误失败。
- 该修复未改变暂停/恢复语义，也未重新执行真实端到端训练。

## 6. 同日追加：暂停改为立即生效（批次级断点）

用户反馈：暂停要等当前 Epoch 结束，希望立即暂停。

### 6.1 修改

- **Trainer**：暂停检查从「Epoch 结束」移到每个 batch 开始前；触发时保存 `checkpoints/pause.pth`，包含模型、优化器、调度器、当前轮、已处理 batch 数、本轮累计 loss/correct/total，以及已完成轮次的 history。
- **可复现的 shuffle**：每个 Epoch 用 `seed + epoch` 重置训练 sampler 的 generator，使恢复时能跳到暂停时的同一批次；恢复时先按 batch 数跳过已处理批次，再继续训练，本轮指标累计已处理部分。
- **JobManager**：恢复与重启恢复优先使用 `pause.pth`，没有时回退 `last.pth`；`recover()` 同样按此判断。
- **界面**：暂停提示改为「当前批次结束后立即停止」，暂停图例显示「恢复后从第 N 轮继续」。

### 6.2 验证

- Python 新增测试：64 张样本、batch 16，暂停发生在第 1 轮第 2 个 batch（`pause.pth` 中 epoch=1、batch=1、partial.total=16）；随后从该断点恢复，history 得到 `[1, 2]`，说明本轮剩余批次接着完成而不是重跑整轮。9 项训练任务测试通过。
- 前端：构建通过；单测 19 项通过（本轮未改逻辑，只改文案）。
- 未执行：真实 MNIST 全量训练下的暂停/恢复耗时观察。

### 6.3 说明

- 暂停仍不打断正在执行的单个 batch（通常几十到几百毫秒），所以是「下一个 batch 边界」而非同毫秒停止。
- 恢复要求训练数据与采样顺序可复现；当前仅支持单机、固定 seed 的 DataLoader，未来若换分布式采样需要重新设计断点。

## 7. 同日追加：训练中存储权重快照（不暂停也能保留中间权重）

老师质疑暂停训练的必要性后，改为补充「存权重」入口：训练继续跑，需要时手动保存当前最佳或当前权重。

### 7.1 修改

- **Python**：新增 `POST /training/jobs/{id}/snapshots`（201）。`source=best` 复制当前 `best_model.pth`；`source=current` 取最近一次落盘的模型权重（优先 `pause.pth`，否则 `last.pth`）并另存为 state_dict。文件写入任务目录 `snapshots/E<epoch>-<source>-<时间>-<序号>.pth`，条目（id、来源、轮次、准确率、文件、大小、时间）追加到 `state.json` 的 `snapshots`，并写一条日志。仅 RUNNING/PAUSING/PAUSED 可用，终态 409；传入非法来源 400。
- **权重列表**：`ExperimentRepository.weight_info()` 把 `snapshots/*.pth` 追加为 `role=snapshot`，模型页的「权重文件」可见；模型新增 `defaultWeight: best_model.pth`，明确自然结束与推理默认使用最佳权重。
- **Java**：`TrainingController` 新增 `POST /{id}/snapshots`（201），`TrainingService.snapshot()` 校验来源并转发；`Job` 增加 `snapshots`，`Model` 增加 `defaultWeight`。
- **前端**：监控任务头新增「存权重」按钮（有已完成轮次时可用），弹窗选择「当前最佳 · E17 · 97.86%」或「当前权重 · 最近第 18 轮」，存储后训练继续；任务详情显示快照胶囊（E17 最佳 / E18 当前）。模型详情新增「默认推理权重」。

### 7.2 验证

- Python：新增快照测试，训练线程保持运行，分别存 `best` 与 `current`，校验文件存在、`current` 中保存的权重值、条目数、非法来源 400、终态 409；10 项训练任务测试通过。
- Java：`TrainingJobApiTests` 新增快照接口测试（best/current 返回 201、非法来源 400）；4 项通过。
- 前端：构建通过；隔离截图核对「存权重」按钮、快照列表与选择弹窗。

### 7.3 说明

- 快照是权重文件归档，不改变当前推理权重；推理仍使用 `best_model.pth`（`defaultWeight`）。
- 快照暂时不参与「微调基础模型」选择；若要基于快照继续训练，需要把快照登记为独立模型，属于后续扩展（第 9 节已升级为一等模型，可直接微调与选用）。
- 快照与暂停互不影响：两者可以同时使用，也可以完全不用暂停、只存快照。

## 8. 同日修复：模型管理看不到快照、时间统一东八区、长下拉可搜索

用户反馈：在 `train_9aa207c9…` 上存了权重，弹窗成功，但模型管理没有；另外时间显示为 UTC ISO，下拉条目多时难找。

### 8.1 快照不显示的原因

该任务当时是 **PAUSED**（只完成 1 轮，97.12%），`ExperimentRepository.catalog()` 只收录 `SUCCEEDED` 的任务，因此 `/models` 里根本没有这个任务的模型条目，快照自然也不会出现在模型列表中。快照文件与 `state.json` 记录本身是正常写入的（`snapshots/E1-best…`、`E2-current…`）。

修复方式见下一节（最初先加了只读「权重快照」面板，随后按用户要求升级为一等模型，面板已被替换）。

### 8.2 时间统一

新增 `frontend/src/utils/time.js` 的 `formatBeijingTime()`：ISO（带偏移）直接换算，SQLite 的 `YYYY-MM-DD HH:MM:SS` 按 UTC 处理，统一输出 `YYYY-MM-DD HH:mm:ss`（Asia/Shanghai）；纯日期与无法解析的文本原样返回。已应用于监控、模型、用户列表；统计历史的 `formatHistoryTime` 保持原行为（测试通过）。新增 3 项单测。

### 8.3 长下拉

给可增长的选项列表加 `filterable`：监控任务选择（原本已有）、识别模型、统计模型筛选、训练数据集/模型结构/基础模型；固定枚举的优化器、调度器、来源、状态不加。Element 下拉自带滚动高度，搜索 + 滚动避免一条很长。

### 8.4 验证

- Python：10 项训练任务测试通过。
- Java：`TrainingJobApiTests` 5 项通过。
- 前端：22 项单测通过（新增时间格式化 3 项），构建通过。
- 截图：监控页时间（更新 19:13:26、暂停于 14:03:50）。

## 9. 快照升级为一等模型（详情 / 删除 / 可切换识别）

用户要求：快照也像模型一样，有详情、可删除、可被切换为识别模型。

### 9.1 设计

快照不再是只读附件，而是 `/models` 的一等条目：

- ID：`model-<任务 ID>-snapN`（如 `model-train_9aa…-snap1`），任务运行中/暂停/完成后都存在，只要快照文件在。
- 字段：`snapshot=true`、`jobId`、`snapshotSource`（best/current）、`bestEpoch`=快照轮次、`accuracy`=存储时的最佳准确率（`current` 为 null）、`trainedAt`=存储时间、`weights`=[该快照文件]、`defaultWeight`=该快照路径。
- **推理**：`selected_predictor()` 识别快照 ID，用任务目录的 `config.yaml` + 快照权重构造 Predictor；`/models/{id}/ready` 同样可用。识别页的模型下拉因此可以直接选快照。
- **微调**：`model_weights()` 支持快照 ID，快照可直接作为「基于已有模型微调」的基础模型。
- **详情**：复用模型抽屉；新增「来源」（权重快照 · 最佳/当前 · E）与「默认推理权重」。
- **删除**：`DELETE /api/models/{snapshot id}` → `ExperimentService` 识别快照 ID → 调用 Python `DELETE /training/jobs/{job}/snapshots/{snapN}` 删除文件与 `state.json` 条目 → 撤销所有选用该快照的账号（`model` 表标记删除、`active_model_id` 清空）。
- **列表**：模型行显示「快照」标签；ID 过长时省略，操作列保持一行。

### 9.2 清理

- 删除上一轮的 `GET /api/training/snapshots` 与模型页「权重快照」面板（与模型列表重复）。
- 保留监控页的任务内快照胶囊（按任务查看）。

### 9.3 验证

- Python：快照测试新增 `ExperimentRepository.models()` 含快照模型、`model_weights()` 解析快照、`remove_snapshot()` 删除文件与条目、重复删除 404；10 项通过。
- Java：`TrainingJobApiTests` 新增快照模型删除（转发 Python）测试，5 项通过。
- 前端：构建通过；截图核对模型列表快照行、来源与默认权重。
- 未执行：真实环境把某个快照切换为识别模型后的识别请求（需要运行中的 Python/Java 与真实快照权重）。

## 10. 下拉菜单分页加载（5 条 + 加载更多，搜索全量）

用户要求：下拉选项超过 5 条时先显示 5 条，点「加载更多」再加 5 条；搜索时不受分页限制，匹配全部选项。

### 10.1 实现

- 新增 `components/LazySelect.vue`，封装 `el-select`：
  - 首屏 `pageSize=5`；底部 `#footer` 显示「加载更多（剩余 N 条）」，每次追加 5 条；
  - 输入搜索时通过 `filter-method` 拦截（阻止 Element 自行过滤），由组件在**全量**选项中过滤并全部展示，底部提示「在全部 N 条中搜索」；
  - 关闭下拉重置为 5 条；当前选中项即使不在本页也会补渲染，避免只显示裸 ID；
  - 支持分组（`groups: [{label, options}]`），供监控页的在线任务/历史实验分组使用。
- 替换范围：监控任务选择、识别模型、统计模型筛选、训练数据集/模型结构/基础模型（含快照）。
- 固定枚举（优化器、调度器、来源、状态）保持普通 `el-select`。

### 10.2 验证

- 隔离截图（12 个模型）：首屏 5 条 + 「加载更多（剩余 7 条）」；点击后 10 条 + 「剩余 2 条」；搜索 `E1` 时展示全部 3 条匹配并提示「在全部 3 条中搜索」。
- 前端构建通过；22 项单测通过（组件无独立单测，交互由截图验证）。

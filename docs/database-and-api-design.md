# 数据库与接口设计方案（与当前实现一致）

修订说明：2026-11-04 起本文档与仓库当前实现保持一致。数据库引擎为本地 SQLite（经 IntelliJ IDEA 内置的 SQLite 驱动能力访问），不再描述 MySQL 方案；尚未实现的接口与校验规则单独标注为「规划」，不混入现状描述。

## 1. 背景与结论

- 数据库使用本地 SQLite 单文件，通过 `org.xerial:sqlite-jdbc`（版本由 Spring Boot 4.1.2 BOM 管理，当前 3.53.4.0）访问，不需要独立数据库服务；IntelliJ IDEA 的 Database 工具窗口可直接打开数据库文件浏览。
- 数据库只保留三张表：`sys_user`（用户）、`model`（模型）、`recognition_record`（识别记录）。
- 训练任务与训练指标沿用现有 `runs/<实验名>/` 目录通过文件承载；审计日志计划使用追加式日志文件，尚未实现。
- 旧版演示 `users` 表已由初始化脚本自动删除；当前 `sys_user` 无预置种子数据，账号由注册接口创建。
- 字段取值使用应用层校验，不写数据库 CHECK 或 ENUM 约束；新增模型结构或数据集时只改代码里的注册表，不改表结构。

## 2. 存储与初始化

- 数据库文件：`backend/data/hdr-users.db`（该目录已加入 Git 忽略）。
- 数据源在 `com.hdr.backend.config.DatabaseConfig` 中创建，使用 `org.sqlite.SQLiteDataSource`，并在连接层开启外键强制（`PRAGMA foreign_keys=ON`）。
- 每次应用启动都会执行 `classpath:schema.sql`（`spring.sql.init.mode=always`），脚本全部幂等（`IF NOT EXISTS`），重复启动不会重复建表。
- `schema.sql` 中包含 `DROP TABLE IF EXISTS users`，用于清理旧版演示表，属一次性迁移语句。

### 账号实体删除兼容迁移

SQL初始化后执行UserDeletionMigration：旧model.created_by为NOT NULL时，在单连接事务中重建为可空，复制原数据并保留约束、额外索引/触发器和sqlite_sequence最高值；外键检查失败则回滚。连接仅在该迁移期间暂停外键检查，提交前foreign_key_check，结束恢复。随后清理所有旧deleted=1账号，并将其模型创建者、识别用户引用置空。正常/仅停用的deleted=0账号不删除，无需重建或清空数据库。

运行时注销在事务内暂缓外键检查，先条件DELETE、成功后清理引用；任一步失败回滚。sys_user使用AUTOINCREMENT且不重置序列，新注册同名账号不能复用原ID。上述迁移会在新版启动时生效，旧实例需重启；不对真实库手工批量执行SQL。

## 3. 设计原则

- 主键统一使用 `INTEGER PRIMARY KEY AUTOINCREMENT`。
- 时间字段使用 `DATETIME`，默认 `CURRENT_TIMESTAMP`；SQLite 不支持 `ON UPDATE CURRENT_TIMESTAMP`，`updated_at` 由写接口在应用层维护（已用于改密和账号注销）。
- 可变、半结构化数据（十类概率、训练配置、指标）使用 `TEXT` 存 JSON 或由文件承载。
- 账号注销物理删除`sys_user`行并释放用户名；模型创建者/识别用户引用置NULL，保留历史。`deleted`列仅兼容旧账号，启动会清理原deleted=1行。模型自身保留既有deleted字段；识别记录业务只追加，账号删除时允许将user_id匿名化。
- 唯一性与引用完整性由数据库约束保证（UNIQUE、FOREIGN KEY、NOT NULL）；取值是否合法由应用层校验保证。

## 4. 数据库表设计

以下 DDL 与 `backend/src/main/resources/schema.sql` 一致。

### 4.1 用户表 sys_user

```sql
CREATE TABLE IF NOT EXISTS sys_user (
    id                   INTEGER PRIMARY KEY AUTOINCREMENT,
    username             VARCHAR(32) NOT NULL,
    password_hash        VARCHAR(100) NOT NULL,
    nickname             VARCHAR(32) NULL,
    role                 VARCHAR(16) NOT NULL DEFAULT 'USER',
    status               INTEGER NOT NULL DEFAULT 1,
    active_model_id      INTEGER NULL,
    active_model_version INTEGER NOT NULL DEFAULT 0,
    last_login_at        DATETIME NULL,
    created_at           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted              INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uk_username UNIQUE (username),
    CONSTRAINT fk_user_active_model FOREIGN KEY (active_model_id) REFERENCES model (id)
);
```

字段说明：

- `password_hash`：BCrypt 摘要；注册接口已实现，密码由服务层用 BCrypt 摘要后存储，明文不落库。
- `active_model_id`：当前用户绑定的活跃模型，外键 `model.id`；游客或未绑定用户为空，切换接口尚未实现。
- `active_model_version`：切换活跃模型时的乐观锁版本号，切换时校验并自增（切换接口尚未实现）。
- `role` 取值 `USER`/`ADMIN`，`status` 取值 1 启用 / 0 禁用，`deleted` 取值 0 未删 / 1 已删。
- 现有查询只返回 `deleted = 0` 的行。
- 当前注销不再写deleted=1，而是直接DELETE；旧deleted=1记录会在新版启动迁移中清理。

### 4.2 模型表 model

```sql
CREATE TABLE IF NOT EXISTS model (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    name          VARCHAR(64) NOT NULL,
    version       VARCHAR(32) NOT NULL,
    architecture  VARCHAR(32) NOT NULL,
    dataset_id    VARCHAR(32) NOT NULL,
    status        VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    weights_path  VARCHAR(255) NULL,
    checksum      VARCHAR(64) NULL,
    created_by    INTEGER NULL,
    created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uk_model_version UNIQUE (name, version),
    CONSTRAINT fk_model_creator FOREIGN KEY (created_by) REFERENCES sys_user (id)
);
```

字段说明：

- 模型表为「引用表」，完整训练配置与指标仍从 `runs/` 目录读取；`weights_path` 只存权重文件的相对路径。
- `(name, version)` 唯一，防止同模型同版本重复登记。
- 尚无面向用户的模型登记接口；启动时内置推理模型 LeNet/lenet-mnist-001 会幂等写入一行，供识别记录引用。
- `created_by`允许NULL，表示原创建账号已删除；删除账号不会把模型转给同名新用户。

### 4.3 识别记录表 recognition_record

```sql
CREATE TABLE IF NOT EXISTS recognition_record (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id         INTEGER NULL,
    model_id        INTEGER NOT NULL,
    client_type     VARCHAR(16) NOT NULL,
    predicted_digit INTEGER NULL,
    confidence      NUMERIC NULL,
    probabilities   TEXT NULL,
    latency_ms      INTEGER NOT NULL,
    success         INTEGER NOT NULL DEFAULT 1,
    error_code      VARCHAR(32) NULL,
    created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_rec_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
    CONSTRAINT fk_rec_model FOREIGN KEY (model_id) REFERENCES model (id)
);

CREATE INDEX IF NOT EXISTS idx_user_time ON recognition_record (user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_model_time ON recognition_record (model_id, created_at);
```

字段说明：

- `model_id` 外键指向模型表，保证识别记录可以回溯「实际使用哪个模型」。
- `probabilities` 为 JSON 数组文本，固定 10 个元素，按 0–9 顺序，数值和约等于 1。
- `success = 1` 的记录保存 `predicted_digit`、`confidence`、`probabilities`；`success = 0` 的记录这三列为空，`error_code` 记录对应状态码。
- 写入与查询接口已实现：`/api/recognition/predict` 落库，`GET /api/recognition/records` 分页查询当前用户历史。

## 5. 文件承载的数据

### 训练任务与训练指标

沿用现有 `runs/<experiment_name>/` 目录，不单独建表：

- `config.yaml`：训练任务参数（数据、模型结构、Epoch、Batch、学习率等）。
- `history.json`：每轮训练/测试 loss、acc、学习率。
- `checkpoints/`：最近与最佳检查点。
- `best_model.pth`、`final_model.pth`：权重。

原历史实验保持只读。在线训练独立保存到 `runs/online/train_<UUID>/`，目录 ID 由服务生成，用户填写的 experimentName 仅为展示名称；state.json 持久化状态、提交者、参数、时间和真实 Epoch 指标。成功后由模型服务加入实验/模型元信息，不写入 SQLite model 表，也不自动激活；失败或取消的任务保留状态与已产生文件，不作为完成模型。

### 审计日志

计划使用 `logs/audit.log` 追加式 JSON Lines，每条包含操作人、动作、目标类型、目标 id、详情、IP、发生时间。只追加、不修改，默认保留 180 天。**尚未实现。**

## 6. 已实现接口

Spring Boot 业务 API，统一 `/api` 前缀，响应结构为 `{code, message, demo, data}`：

| 接口 | 说明 | 主要落点 | demo |
| --- | --- | --- | --- |
| `GET /api/health` | 服务健康状态 | — | false |
| `GET /api/dashboard/summary` | 概览：模型数、活跃数、任务数、最优准确率与轮次 | 汇总 Python `/experiments`、`/models` | false |
| `GET /api/models` | 模型列表 | Python `/models`（文件指标） | false |
| `GET /api/training/tasks` | 训练任务列表 | Python `/experiments`（runs/ 目录） | false |
| `GET /api/training/tasks/{id}` | 任务详情，id 规则见第 7 节 | Python `/experiments/{id}` | false |
| `GET /api/training/options` | 训练配置选项 | Python `/training/options`（注册表） | false |
| `POST /api/training/jobs` | 提交真实训练，HTTP202 表示已接收 | Python 单任务训练管理器 | false |
| `GET /api/training/jobs` | 查询有权查看的在线任务 | state.json | false |
| `GET /api/training/jobs/{id}` | 在线任务配置、指标、日志与状态 | state.json | false |
| `POST /api/training/jobs/{id}/cancel` | 申请取消，不伪造立即停止；已暂停任务直接置为取消 | Python 训练管理器 | false |
| `POST /api/training/jobs/{id}/pause` | 申请暂停，在当前批次结束后生效并保留断点 | Python 训练管理器 | false |
| `POST /api/training/jobs/{id}/resume` | 从最后一个 checkpoint 断点继续训练 | Python 训练管理器 | false |
| `POST /api/training/jobs/{id}/snapshots` | 训练中存储权重快照（`best` 当前最佳 / `current` 当前权重），返回 201 | Python 训练管理器 | false |
| `DELETE /api/training/jobs/{id}/snapshots/{snapshotId}` | 删除一个权重快照文件与记录 | Python 训练管理器 | false |
| `GET /api/users` | 用户列表与用户名搜索 | sys_user | false |
| `DELETE /api/users/{id}` | 管理员注销普通用户，禁止管理员目标 | sys_user实体删除 | false |
| `POST /api/auth/register` | 用户注册 | sys_user | false |
| `POST /api/auth/login` | 登录并返回 JWT | sys_user | false |
| `GET /api/auth/me` | 校验 JWT 后返回当前数据库中的用户身份 | sys_user | false |
| `POST /api/auth/password` | 已登录用户验证原密码并修改自己的密码 | sys_user | false |
| `POST /api/auth/deactivate` | 当前用户验证密码后自助注销 | sys_user实体删除 | false |
| `GET /api/statistics/summary` | 近7天识别统计，scope=self 当前账号 / scope=all 仅管理员全量（北京时间） | SQLite recognition_record | false |
| `POST /api/recognition/predict` | 识别，multipart PNG | 转发 Python `/predict` | false |
| `GET /api/recognition/records` | 当前用户识别历史，分页，可按 model/clientType/success 筛选 | recognition_record | false |
| `POST /api/recognition/records/{id}/verify` | 对当前用户自己的识别结果做人工判定（正确/错误），写入 verified | recognition_record | false |
| `GET /api/recognition/record-filters` | 当前账号历史中的去重模型标识及未筛选总数 | recognition_record | false |

模型服务（FastAPI，仅 Spring Boot 内部调用，127.0.0.1:8000）：

- 原 `GET /health`、`POST /predict`、`GET /experiments`、实验详情、`GET /models`、`GET /datasets`、`GET /model-types`、`GET /training/options` 保留。新增 `POST/GET /training/jobs`、`GET /training/jobs/{id}`、`POST /training/jobs/{id}/cancel`、`POST /training/jobs/{id}/pause`、`POST /training/jobs/{id}/resume`。Python 接口是本机受信任的内部接口，浏览器通过 Java 的 JWT/归属校验访问，不应暴露到外网。

## 7. 校验与错误规则（已实现）

- 响应统一为 `{code, message, demo, data}`；统计接口已改为真实历史聚合，`GET /api/statistics/summary` 返回 `demo=false`。
- 鉴权范围：`/api/**` 除 `/api/health`、`/api/auth/register`、`/api/auth/login` 外均要求 `Authorization: Bearer <token>`。校验签名、issuer、过期时间、uid/subject，以及数据库中的删除和停用状态；角色以当前数据库为准，不信任客户端缓存或 JWT 中旧的 role。
- `GET /api/users`：仅 ADMIN 可访问，普通用户返回 403；未登录或凭证失效返回 401。`search` 超过 50 字符返回 400；查询去除首尾空格，按用户名忽略大小写包含匹配；只返回 `deleted = 0` 的行。
- `POST /api/auth/register`：`username` 匹配 `^[A-Za-z0-9_]{3,32}$`（否则 400）；`password` 6–64 位、不能全部为空白、UTF-8 编码不超过 72 字节，不裁剪正常密码中的空格（否则 400）；`nickname` 不超过 32 字符（否则 400）。用户名重复返回 409；角色固定 USER，成功返回 `{id, username, nickname, role, status, createdAt}`。
- `POST /api/auth/login`：用户名不存在或密码错误返回 401（统一提示）；`status=0` 返回 403；成功返回 `{token, tokenType:"Bearer", user:{id, username, nickname, role}}`，JWT 为 HS256，有效期默认 24 小时（`app.jwt.expiration-hours`）。通过 JWT_SECRET 设置私有密钥；未配置时每次启动生成随机密钥，重启后旧 token 无效，不再使用公开固定的开发密钥。
- `GET /api/auth/me`：成功返回 `{id, username, nickname, role}`，不返回密码摘要。缺失/伪造/过期 token，或账号已停用/删除时返回 401。
- `POST /api/auth/password`：请求 `{oldPassword,newPassword}`，操作对象只能是 JWT 验证后的当前用户，不接受目标用户 ID。原密码错误、新密码不合法或与原密码相同返回 400；未登录或旧 token 失效返回 401；并发更新时旧哈希已变化返回 409。成功返回 code=200、demo=false、data=null，并要求重新登录。只更新 password_hash 与 updated_at，不改变昵称、角色或其他账号。
- `POST /api/auth/deactivate`：请求 `{password}`，目标只取服务端验证后的当前身份，所有角色均可使用。空白/超过72个UTF-8字节/错误密码400，失效会话401，并发密码或状态变化409。成功200、demo=false、data=null，事务内DELETE用户记录；成功后客户端清理对应Token并返回登录。允许同名重新注册，新ID且固定USER，不继承旧历史/管理员角色，旧Token仍为401。关联model.created_by和recognition_record.user_id置NULL，保留模型/识别历史；没有恢复入口，也不自动停止已受理训练。
- `DELETE /api/users/{id}`：仅数据库当前角色ADMIN可调用；普通用户403，匿名401。id必须为正数（400），不存在或已注销404；目标只能为USER，ADMIN目标及管理员自己403（管理员可在个人中心自助注销）。更新SQL再次约束目标role=USER/deleted=0，若角色或状态已变化返回409；成功200实体删除并从列表移除，可注销已停用但未删除的普通用户。新账号注册获得不同ID。DELETE与历史引用置空位于同一事务，更新条件不匹配不会改动引用，不删除模型或训练文件。
- JWT 增加 credential 标记，使用签名密钥对当前用户 ID 和 BCrypt 哈希生成 HMAC 标记，token 不包含原密码或 BCrypt 哈希。每次鉴权对照当前密码状态，改密后该账号全部旧 token 失效；升级前不含标记的旧 token 需重新登录。此机制不等于通用 token 撤销列表。
- 请求体为空或 JSON 损坏返回 400，Content-Type 不支持返回通用 415 提示，不再把认证错误提示为图片上传错误。
- 在线训练参数沿用 `/training/options` 的统一契约，Java 保留原始 JSON 数字类型交由 Python 校验，拒绝额外字段、无效类型/范围和未支持组合。ownerId/ownerName 只从 Java 当前身份取得，浏览器不能指定。仅使用已有本地数据，不下载新数据集。
- 在线训练可选 `modelName`，与 `experimentName` 分别用于模型和训练任务展示。名称支持 1–64 个英文字母、数字、下划线和连字符，以字母或数字开头。模型名称写入任务配置的 `model.display_name`，由 `/models` 返回。留空时沿用架构名称。模型 ID 和存储目录仍由系统生成。
- 在线训练可选 `baseModelId`，用于在已登记模型的最佳权重上继续训练（微调）。Java 先按当前用户可见的模型列表校验该 ID，Python 再按注册表解析权重路径。**允许跨数据集微调**（例如用 MNIST 上训练的模型继续训练 EMNIST），只要求所选数据集与该模型架构是受支持的组合；`baseModelId` 使用 `/models` 返回的模型标识（历史模型如 `lenet-mnist-001`，在线模型如 `model-train_…`），空字符串与未提供等价，表示从零开始。微调任务会使用新的优化器/学习率，并在完成后登记为独立的新模型，不覆盖基础模型。
- 训练中的任务可随时 `POST /training/jobs/{id}/snapshots` 存储权重快照，不需要暂停：`source=best` 复制当前 `best_model.pth`（历史最佳），`source=current` 取最近一次落盘的模型权重（`pause.pth` 或 `last.pth`）。快照写入任务目录的 `snapshots/`，记录在 `state.json` 的 `snapshots` 中。**快照是一等模型**：`/models` 会为每个快照返回 `id=model-<任务 ID>-snapN`、`snapshot=true`、`jobId`、`snapshotSource` 的条目，可用于识别推理、模型详情与微调；删除时走 `DELETE /training/jobs/{id}/snapshots/{snapN}`（Java 的 `DELETE /api/models/{snapshot id}` 会转发到该接口并撤销用户选择）。快照不改变任务本身的 `best_model.pth`，任务自然结束后默认权重仍是最佳权重。只有未结束任务可存，结束或终态返回 409。
- 在线任务 ID 为 `train_` 加32位十六进制 UUID，非法 ID 400，不存在404；并发训练或终态任务取消返回409。状态为 QUEUED/RUNNING/PAUSING/PAUSED/CANCELLING/SUCCEEDED/FAILED/CANCELLED。暂停在当前批次结束后立即生效，写入 `checkpoints/pause.pth`（模型、优化器、调度器、当前轮/批次与已完成统计）；恢复从该断点继续本轮剩余批次，不重跑已完成部分。若进程重启，恢复同样优先使用 `pause.pth`。取消后保留最后完整 Epoch，不伪造100%或准确率；已暂停任务可直接取消（不再请求停止）。提交返回 HTTP202、统一响应 code=200，表示已接收，最终成功必须看状态。服务重启时，仍有断点的活动任务转为 PAUSED 可恢复，没有断点则标记 FAILED。
- 普通用户仅能列出、读取和取消自己的在线任务，越权详情/取消403；ADMIN 可管理全部。成功在线实验与模型的列表、详情、概览也执行归属过滤，避免从历史接口绕过；原 lenet_mnist 等无 owner 的历史实验共享只读。
- Python 不可用或任务请求超时返回明确503，不回退演示数据。提交超时意味着结果不确定，应先刷新任务列表再决定是否重试。进度按完整 Epoch 计算，前端每2秒轮询。
- `GET /api/training/tasks/{id}`：数字 `1` 是现有实验 `lenet_mnist` 的别名；`0` 返回 400；其他数字返回 404；非数字须匹配 `[A-Za-z][A-Za-z0-9_-]{0,63}` 实验标识格式，否则 400。
- `GET /api/training/options`：登录后返回内置数据集与全部自定义数据集（管理员维护、所有登录账号共享）。自定义项包含 `source=upload`、`classCounts`、`trainCount`、`validationCount`、`datasetVersion`、`splitMode`、`trainable` 与 `reasons`。不可训练的数据集 `availability=unavailable`，训练页禁选并显示第一条原因；训练和微调共用同一份选项与兼容矩阵。
- `POST /api/training/datasets`：仅 ADMIN 可导入，普通用户 403、匿名 401。multipart 提交 `file`（ZIP ≤ 10 MiB）、`name`（1–64 字符）、`validateOnly`（默认 true）。ZIP 支持两种结构：顶层 `0–9`，或顶层 `train/`、`test/` 下再分 `0–9`；两者都允许再套一层外层文件夹，但不能混用，显式划分必须同时有 train 和 test。**每个文件必须是 28×28 像素的 8 位灰度 PNG**（PNG 是唯一接受的格式；白底黑字自动逐像素反色，RGB/RGBA/调色板、JPEG 和其他尺寸一律 400），系统不缩放、不裁剪。未划分时按每类约 8/2 自动划分，只有一张的类别留在训练集。去重后的有效图片至少 20 张、0–9 每个数字至少 1 张、训练集覆盖十类、测试集非空，否则 400；超出文件或解码额度 413。返回 `splitMode`（auto/explicit）、各类数量、训练/测试数量、重复数与各类缩略图。确认导入后保存并返回 `datasetId` 和版本。
- `GET/POST/DELETE /api/admin/datasets*`：仅 ADMIN 可管理自定义数据集，普通用户 403、匿名 401；Java 校验后代理到 Python 的 `/admin/datasets*`。`GET /api/admin/datasets` 返回每个数据集的名称、创建者、版本、划分方式、训练/测试图片数、各类别数量、`trainable`/`reasons` 与更新时间；`POST /api/admin/datasets` 以 `{name}` 新建空数据集（无需导入，名称不可重复）；`GET /api/admin/datasets/{id}/images?split=train|test&page=1&size=60&label=all|0–9` 分页返回图片名、标签、字节数和 28×28 PNG 缩略图的 base64；`POST .../images` 以 multipart 提交 `split`、`label`、1–20 个 `files`（单张 ≤ 2 MiB、合计 ≤ 16 MiB，仅 28×28 灰度 PNG，服务端不缩放），整批成功或失败；`DELETE .../images` 提交 `{split, names}`（1–200 张），允许删到数据集不再满足训练条件。未知数据集 404，参数不合法 400，超限 413，Python 不可用 503。图片存放于 `model-service/.runtime/uploaded-datasets/custom_<id>/images/<train|validation>/<0–9>/<hash>.png`，增删后立即重建 `train.npz`、`validation.npz`、类别计数、归一化参数与 `datasetVersion`；不满足训练条件时删除派生的 npz 并记录原因，补齐后自动重建。旧数据集首次访问时由 npz 补建图片目录。
- `POST /api/recognition/predict`：multipart 字段 `file`；文件不超过 2 MB（超限 413）；仅支持 PNG（否则 400）；图片宽高不超过 4096 像素；空文件返回 400。
- `POST /api/recognition/predict-sequence`：同样的PNG上传/登录/来源约束，单行1–8位且数字间留空隙。成功返回 `{text,digits,modelId,historySaved}`；text为字符串保留前导零，digits按从左至右排列，每项含prediction/confidence/probabilities/modelId/box，box为输入图片像素坐标 `[left,top,right,bottom]`。用户当前模型在请求开始固定，整串共用，不接受前端指定其他模型。
- `POST /api/recognition/predict-scattered`：登录后上传一个 PNG `file`（最多 2 MB，宽高各不超过 4096 像素）。支持画布或图片中任意位置的 1–8 个分开数字。客户端可将 JPEG 转成 PNG 再提交。返回 `{text,digits,modelId,historySaved,recordId}`，逐位结果的 `box` 是相对于提交图片的半开像素坐标 `[left,top,right,bottom]`。输出大致按行从上到下、每行从左到右排列，保存为一条历史，历史置信度为逐位平均值。
- `POST /api/recognition/preview`：登录后上传一个 `file`（PNG），使用当前账号模型返回单数字预测。预览请求不写历史。
- `POST /api/recognition/predict-ordered`：登录后按书写顺序提交 1–8 个同名 `files` 字段，每张 PNG 最大 256 KB，宽高各不超过 512 像素。支持 `X-Client-Type` 和可选 UUID 字段 `submissionId`。服务端固定一次模型选择并从图片重新识别，返回 `{text,digits,modelId,historySaved}`；`digits` 按提交顺序，`box` 为 `null`。一次成功完成保存一条带逐位平均置信度的历史，失败可重试。已有相同账号与 `submissionId` 的历史时返回原结果，避免重复写入。修改笔画后，客户端用新 ID 完成。
- 历史表新增可空 `predicted_text TEXT`，启动增量迁移，不删除旧数据。`GET /api/recognition/records` 新增predictedText，旧单数字记录自动回退为原数字字符串。数字串一次提交写一行：predicted_digit为NULL，confidence为逐位置信度的算术均值（非整串正确概率），predicted_text为整串，probabilities为逐位详情JSON；失败行text为空。单数字原字段保持原含义，删除仍仅按当前用户。
- `POST /api/models/{id}/activate`：PC 网页端管理员可切换自己账号的当前识别模型。普通账号或声明为 Android 的请求返回 403。目标需出现在可见模型列表中，且 Python 确认权重可加载。目标不存在返回 404，服务或权重异常时保留原选择。成功返回 200。`GET /api/models` 的 active 表示该账号当前选择，默认 lenet-mnist-001。每个账号在 sys_user.active_model_id 中最多保存一个选择。
- `GET /api/models` 的 `datasetId` 来自训练实验配置或旧实验登记元信息。激活非内置模型时采用该标识写入 `model.dataset_id`。来源缺失时返回 502，保留原模型选择。已登记模型再次激活时，可据实验元信息修正历史登记值。
- `DELETE /api/models/{id}` 仅管理员可删除已成功的在线训练模型。操作永久移除最佳权重、最终权重和两份检查点，清空所有账号对该模型的选择并回到内置默认模型。训练任务、指标及识别历史继续保留。匿名请求返回 401，普通用户返回 403，未知模型返回 404，内置或未成功任务返回 409。文件删除失败返回 503，管理员可用相同 ID 重试。已开始的并发推理可能完成。
- 删除要求 Java 和 Python 访问同一个在线训练目录。默认是 `model-service/runs/online/`，Java 默认相对于 `backend` 工作目录解析。若定制目录，两端配置同一个绝对路径 `HDR_TRAINING_ROOT`。
- 预测时 modelId 由 Java 从当前账号选择中读取，Python 只执行本次指定模型，不修改全局默认模型；结果 modelId 必须一致，历史使用本次模型记录。切换不会重新训练、覆盖权重或改变其他账号选择。
- 识别来源请求头 `X-Client-Type` 接受 `WEB` / `ANDROID`，缺省 `WEB`，其他值 400；该字段仅用于来源展示，不作为权限依据。Android 上传 PNG 时发送 `ANDROID`。
- 识别成功响应新增 `data.historySaved`：`true` 表示历史已落库，`false` 表示识别成功但历史未保存；PC 与 Android 保留结果并显示保存失败提示。写入异常记录 WARN 日志；推理失败时保留原错误响应，历史写入失败另记日志，不改写成识别成功。未增加自动重试或持久化队列，不保证数据库故障期间的历史能够补写。
- `GET /api/recognition/records`：`page ≥ 1`、`size 1–100`（否则 400）；未登录 401；仅返回当前用户记录，按 `created_at`、`id` 倒序分页；`success = 0` 的记录 `predictedDigit`、`confidence` 为 null。可选筛选 `model`（匹配“模型”列显示的 `model.version`，去空格、长度 ≤ 80，否则 400）、`clientType`（仅 `WEB`/`ANDROID`，否则 400）、`success`（仅 `0`/`1`，否则 400），三者 AND 组合；无匹配返回空列表且 `total=0`。每条记录新增 `verified`：`1` 人工判定正确、`0` 人工判定错误、`null` 未判定。
- `POST /api/recognition/records/{id}/verify`：请求 `{correct: true|false}`，对应识别结果页的「正确 / 错误」按钮，可重复提交以修改判定。仅能操作当前账号自己的记录（他人记录与不存在都返回 404，不泄露存在性）；识别失败（`success=0`）的记录返回 409；参数缺失返回 400；未登录 401。成功写入 `verified` 与 `verified_at`（`CURRENT_TIMESTAMP`），返回 `{id, verified}`。该判定独立于原 `success`（提交是否成功），不修改 `success`/`error_code`。
- 统计接口 `/api/statistics/summary` 新增人工判定口径（按识别发生日、与现有 7 天窗口一致）：`verifiedCorrect`、`verifiedIncorrect`、`unverified`（窗口内未标记的记录数）、`verifiedCorrectTrend` 与 `verifiedIncorrectTrend`（各 7 天每日条数）。「识别次数」的成功/失败仍表示提交是否成功，人工判定单独统计。
- `GET /api/recognition/record-filters`：需登录，返回 `models`（当前账号历史中的去重模型标识，按使用次数降序、标识升序）和 `total`（该账号全部日期的未筛选历史总数）；只读 SQLite，不依赖 Python 服务。
- `DELETE /api/recognition/records`：需登录，仅按服务端当前身份删除该账号全部识别历史（含成功、失败和各客户端来源）；不接受客户端指定目标用户，管理员同样只能清除自己。成功 200 / demo=false，data 为删除条数；空历史重复清除仍成功，未登录 401。不删除账号、模型或其他用户记录。PC 与 Android 都需确认弹窗后提交。删除语句之后新产生的识别记录不受影响。
- 分页偏移使用 64 位运算，超出记录范围返回空列表；`createdAt` 沿用 SQLite 的 UTC 字符串（`YYYY-MM-DD HH:mm:ss`），PC 明确转为北京时间显示。既有记录不迁移，不把旧 UTC 时间改存为本地时间。
- 全局异常：400 请求参数不合法、404 不存在、413 文件超限、415 媒体类型错误、502/503/504 Python 服务响应异常/不可用/超时、500 兜底。

## 8. 尚未实现（规划）

以下内容目前没有对应实现，开发时以本节为方向，落地后移入上文并同步校验规则：

- `sys_user` 管理写路径：启停用户 `PATCH /api/users/{id}/status`、切换活跃模型 `POST /api/users/{id}/active-model`（乐观锁，冲突返回 409）。
- `model` 登记与管理：`POST /api/models`（按 `weights_path` 计算 SHA-256 `checksum`）、`GET /api/models/{id}`、`PATCH /api/models/{id}/status`。
- 审计日志文件。
- 以下取值规则待上述写接口落地后在 Spring Boot 校验层实现：`status` 0/1；`model.status` DRAFT/PUBLISHED/DISABLED/ARCHIVED；`architecture` 注册表（当前 LENET、CNN）；`dataset_id` 注册表（当前 MNIST）。

## 9. 后续约定

- 本文与当前实现保持一致；数据库结构或接口发生变更时，应同步更新本文并在 `docs/ai-history/` 追加工作记录。
- 新增数据集或模型结构时，更新应用层注册表与对应测试，参见 `docs/guides/adding-datasets.md`。
- 需求说明书第 5 章与本文不一致处以本文为准。

数字串置信度升级：已有成功数字串且confidence为空时，启动迁移按有效逐位详情回填均值；详情损坏、不完整或数值非法时保留空值。单数字记录与失败记录保持原语义。

识别统计（2026-11-18 更新）：`GET /api/statistics/summary` 需登录，可选 `scope=self`（默认）或 `scope=all`；`scope=all` 仅 ADMIN 可用，普通用户返回 403，非法值返回 400。`scope=self` 按服务端当前账号过滤；`scope=all` 聚合全库 `recognition_record`，包含已注销账号留下的 `user_id IS NULL` 匿名记录。不依赖 Python。统计窗口为北京时间今天及之前6天，返回dates（完整年月日）、recognitionTrend（每天已保存提交数，含失败）、digitDistribution（0–9成功结果逐位计数，数字串00127贡献两个0、一个1、一个2、一个7）、modelNames/modelUsage（模型标识与成功提交数）、successCount/failureCount。趋势和模型使用都按一次提交计一次。缺失日期补0，无数据返回真实零值/空模型列表，查询失败不回退演示值。清除历史后重新计算；已清除记录不再计入，已注销账号匿名化的记录仅在 `scope=all` 中保留。下方历史列表仍包含所有日期。

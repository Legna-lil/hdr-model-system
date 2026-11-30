# 识别历史落库与查询（recognition_record）

- 任务日期：2026-11-11（Asia/Shanghai）。
- 技术栈：Java 21、Spring Boot 4.1.2、Spring JDBC、SQLite。

## 1. 任务目标与范围

把每次 `/api/recognition/predict` 的识别结果持久化到 `recognition_record`，并新增分页查询接口与统计页底部历史列表。成功与失败都落库；仅当前登录用户可见自己的历史。上方的识别统计图表仍为演示数据，不在本轮改为真实聚合。

## 2. 修改内容

| 文件 | 改动 |
| --- | --- |
| backend/src/main/resources/schema.sql | `recognition_record.predicted_digit`、`confidence` 改为可空，失败记录存 NULL |
| backend/src/main/java/com/hdr/backend/config/RecognitionRecordMigration.java | 新增：重建旧表使两列可空并保留数据、校验外键 |
| backend/src/main/java/com/hdr/backend/config/DatabaseConfig.java | 注册识别记录迁移 Bean |
| backend/src/main/java/com/hdr/backend/repository/ModelRepository.java | 新增：幂等登记内置模型 LeNet/lenet-mnist-001，按 version 解析模型 id |
| backend/src/main/java/com/hdr/backend/repository/RecognitionRecordRepository.java | 新增：插入记录与按用户倒序分页查询 |
| backend/src/main/java/com/hdr/backend/dto/RecognitionData.java | 新增记录与分页响应 DTO |
| backend/src/main/java/com/hdr/backend/service/RecognitionService.java | `predict(file,userId)`：成功/失败均落库，耗时与错误码记录 |
| backend/src/main/java/com/hdr/backend/controller/RecognitionController.java | `predict` 注入当前用户；新增 `GET /api/recognition/records` |
| frontend/src/api/index.js | 新增 `getRecognitionRecords(page,size)` |
| frontend/src/views/Statistics.vue | 页底新增识别历史表格与分页，修正演示数据提示 |
| docs/database-and-api-design.md、PROJECT_OVERVIEW.md | 同步接口与表结构现状 |

## 3. 实际测试及结果

| 检查 | 结果 |
| --- | --- |
| 后端 `mvn clean test` | 通过，36 项测试 0 失败 0 错误（新增识别记录接口 4 项、迁移 1 项） |
| 前端 `npm run build` | 成功 |
| 浏览器人工冒烟 | 未执行（本地未启动前后端服务），接口行为以自动化测试为准 |

新增测试覆盖：内置模型幂等登记、历史接口未登录 401、page/size 非法 400、按用户隔离与倒序分页、失败记录 digit/confidence 为 null、迁移重建后数据保留且两列可空。

## 4. 遗留问题

1. `client_type` 固定为 `WEB`，未区分 Android 等客户端来源。
2. 当前仅登记一个内置推理模型，未来多模型需扩展模型登记与 `model_id` 解析。
3. 统计页上方图表仍为演示数据，尚未由 `recognition_record` 真实聚合。
4. 识别记录写入失败时被静默忽略（不阻断识别结果），目前无告警或重试。

## 5. 同日追加：修复缺失接口被误报为 500

现象：统计页识别历史报“历史加载失败 / 服务器内部错误”。定位为后端运行旧代码时 `/api/recognition/records` 尚未存在，而全局异常处理器把 `NoResourceFoundException`（本应为 404）统一吞成 500，导致误导性提示。

处理：`GlobalExceptionHandler` 新增 `NoResourceFoundException` 处理，缺失接口返回 404 与“接口不存在或路径错误”；后端重新构建测试 36 项通过。用户在本地重启后端（加载新接口）后历史列表即可正常显示。诊断过程中写入开发库的临时账号与记录已清理。

## 6. 同日追加：修复 confidence 整数值导致历史查询 500

现象：数据库已有识别记录，但统计页仍报“历史加载失败 / 服务器内部错误”。定位为 SQLite `confidence` 列为 NUMERIC 亲和，整数值置信度（如 1.0）会被自动存成 INTEGER；查询映射器按 `(Double) getObject("confidence")` 强转，遇 Integer 抛 `ClassCastException`，被全局异常处理器转成 500。此前测试用 0.9 等小数，未覆盖该情况。

处理：`RecognitionRecordRepository` 的行映射改为对 `predicted_digit`、`confidence` 用 `Number` 安全转换（`intValue`/`doubleValue`），并新增 `confidence=1.0` 的回归测试。后端 37 项测试通过；用户重启后端即可正常显示。

## 7. 同日追加：识别历史问题验证与修复

### 目标与复现

验证代码审查提出的问题，仅修复能够确认的问题，补上预测、保存、查询的完整回归链路。

- 修复前后端针对性测试：13 项中出现 2 个断言失败、3 个缺失保存状态字段错误。确认 Android 请求的成功/失败记录均被写成 WEB；`page=1073741825&size=20` 发生 int 溢出，错误返回已有第一页记录。
- 前端把原查询逻辑提取后运行行为测试，3 项均失败：旧请求覆盖新页、旧错误污染新结果、UTC 时间没有转换。修复后同组测试通过。
- 原预测接口测试使用未登记的 `test-model`，只断言推理响应；历史测试直接插入记录，未验证预测后真实落库。本次补齐该测试缺口。

### 修改内容

- `RecognitionService` 不再静默忽略历史写入失败，记录包含用户 ID、模型/来源、成功状态的 WARN 日志；不记录图片、密码或 Token。
- 成功推理响应新增 `historySaved`，落库失败时仍返回实际识别结果，PC/Android 明确提示“历史保存失败”。上游传回的保存状态不会被直接信任，由 Java 实际写入结果决定。
- `RecognitionController` 接收 `X-Client-Type`，仅允许 WEB/ANDROID，缺省 WEB；Android 上传 PNG 时发送 ANDROID，成功与失败记录均保留来源；统计页新增来源列。来源字段不参与权限判断。
- 分页偏移改为 long 运算；前端只允许最新请求修改数据、错误和加载状态。
- SQLite 时间继续存 UTC，统计页转换为北京时间并标注；不修改或重新解释既有数据。
- 新增数据库触发器故障注入测试：主动拒绝写入，确认推理结果保留、保存状态为 false、成功/失败保存异常均有日志，测试后移除触发器。
- 正常预测使用内置模型标识，经 HTTP 上传→模拟 Python HTTP 服务→真实 SQLite→历史 HTTP 查询，验证当前用户记录、模型与概率。这里的 Python 返回值为测试夹具，不是实际模型准确率实验。

### 实际验证与限制

- 后端完整测试两轮均通过 41 项（0 失败、0 错误、0 跳过），最终一轮包含新增 HTTP 历史查询断言。命令：在 backend 下使用 Java 21，`mvnw.cmd -o -B -ntp -Dmaven.repo.local=target/local-maven/repository -DargLine=-Djdk.net.unixdomain.tmpdir=. test`；最终日志 `backend/target/recognition-review-final.log`（忽略的构建目录）。
- 前端 Node 全部 11 项通过；Vite 构建成功，仍提示部分产物超过 500 kB。
- 沙箱首次禁止 Java 回环连接，允许本机临时端口后执行后端测试；所有测试使用 `backend/target` 数据库，不操作开发账号库。
- Android 离线 `:app:testDebugUnitTest :app:assembleDebug :app:lintDebug` 通过：6 项单元测试、Debug APK 构建成功，Lint 为 0 errors / 15 warnings。沿用现有 Gradle、依赖及项目本地缓存，没有修改构建配置或新增依赖。日志 `frontend_android/.gradle/recognition-history-verification.log`（忽略目录）。
- 本次没有执行浏览器人工操作或 Android 设备仪器测试；ADB 的只读设备查询因本地守护连接失败而未取得设备列表，不能宣称完成手机实机联调。后端推理上游使用临时 HTTP 测试服务，没有运行 Python 模型或评估准确率。
- 测试服务随测试进程退出；Android 本次 Gradle daemon 日志确认正常退出，删除本次生成的零字节 socket 临时文件。不重启或终止用户自行启动的服务。

### 遗留限制

- 数据库不可写时只做提示与日志，不提供自动补写、队列或无限重试，历史仍可能缺失。
- 旧记录的 WEB 来源无法可靠反推是否来自 Android，不批量改写。
- 仍只登记当前内置推理模型；统计图表仍为明确标注的演示数据，未在本次改为真实聚合。

## 8. 2026-11-12：清除自己的历史与 Android 历史页面

### 任务目标与修改

- 新增 `DELETE /api/recognition/records`，以已鉴权的用户 ID 执行单条参数化 DELETE，绝不从 URL/请求体读取目标用户 ID。普通用户与管理员都只能删除自己的成功/失败记录，返回删除条数，支持重复清空。
- PC 统计页历史区域新增“清除全部历史”，确认不可恢复提示后才提交，完成后重置到第一页；取消不请求接口，失败显示原因。确认期间身份变化则取消操作，提交时固定原确认身份 Token。
- Android 底栏调整为“数字识别 / 识别历史 / 我的”，新增独立 HistoryScreen / HistoryViewModel，支持当前账号历史分页、刷新、空数据、加载及错误状态，展示数字、置信度、模型、北京时间与耗时。
- Android 清除操作同样先确认，清除后重新查询第一页；会话变化清理旧历史状态并取消旧请求，确认框随会话重建，防止切换账号后沿用旧确认。新页面继续复用 Repository 与现有鉴权链路。
- 本次不新增依赖，不修改数据库表结构、开发账号数据或 Python 模型，保留上一任务尚未提交的图片上传改动。

### 测试与遗留限制

- 新增真实 HTTP + SQLite 回归测试，修复前因缺少 DELETE 路由失败；覆盖匿名拒绝、管理员仅删除自己、伪造其他 userId 无效、其他用户历史保留、成功/失败及 WEB/ANDROID 全部清除、重复清除、模型记录保留，并增加普通用户自助清除断言。
- PC Node 测试 13 项通过，生产构建通过（仍有大体积产物提示）。确认弹窗未进行浏览器人工操作验证。
- 后端最终完整 Maven 测试 42 项通过（0 失败/错误/跳过），包括普通用户与管理员的自助清除；日志 `backend/target/clear-history-final.log`。仅操作 target 测试库，不操作开发识别记录。
- Android 离线单元测试 6 项通过、Debug APK 构建成功、Lint 0 errors / 18 warnings；日志 `frontend_android/.gradle/history-clear-final.log`。这 6 项为既有单元测试，不等同于新增页面的设备验收；本次未执行模拟器/真机确认框与列表操作验证。
- 测试进程正常结束，未启动常驻前后端服务，清理本次 Gradle 产生的零字节 socket 文件。
- 删除针对执行时已存在的记录，仍在推理中的请求可能随后写入新历史；清除并不停止识别或禁止后续保存。删除不可撤销，不提供回收站。

2026-11-17 的真实统计与图表标签调整记录已归并至 [11月17日开发记录](2026-11-17-number-sequence.md)，原日期、技术细节和测试结果完整保留。

## 9. 2026-11-18：统计分析范围切换与识别历史筛选

### 任务目标

在统计页为管理员增加统计范围切换（全部用户 / 仅自己），普通用户固定只看自己且不显示切换入口；不做按单个用户下钻。识别历史列表增加“模型 / 来源 / 成功失败”三个筛选维度，支持单独查看某个模型的记录。筛选只作用于历史列表，不联动顶部图表；清除全部历史仍清除当前账号全部记录。

### 修改内容

- `StatisticsService.summary` 改为 `summary(long userId, boolean allUsers)`，按范围动态拼接 `user_id` 条件；`scope=all` 聚合全库记录，包含已注销账号的 `user_id IS NULL` 匿名记录，其余统计口径不变。
- `ManagementController` 的 `GET /api/statistics/summary` 新增可选 `scope`（`self` 默认 / `all`），非法值 400，`all` 仅 ADMIN 可用否则 403。
- `RecognitionController` 的 `GET /api/recognition/records` 新增可选 `model`、`clientType`、`success` 参数及对应校验；新增 `GET /api/recognition/record-filters` 返回当前账号出现过的去重模型标识。
- `RecognitionRecordRepository` 新增带筛选的 `findPage(...)`（列表与 total 共用动态 WHERE，全部参数化）和 `findFilters(...)`，保留原 3 参方法委托给新方法。
- `RecognitionData` 新增 `RecordFilters(List<String> models)`。
- 前端 `api/index.js`：`api.statistics(scope)` 携带 scope；`getRecognitionRecords(page,size,filters)` 仅合并非空筛选值；新增 `getRecognitionRecordFilters()`。
- `Statistics.vue`：管理员显示“全部用户 / 仅自己”单选并随 scope 刷新统计，标题与口径提示动态化；历史面板增加模型/来源/状态三个可清空筛选器与“清除筛选”，变化即回到第 1 页；筛选选项加载失败仅提示并禁用模型下拉。
- `docs/database-and-api-design.md` 同步接口、参数与校验规则。

### 实际测试及结果

- 后端全量 Maven 测试 53 项通过（0 失败 / 0 错误 / 0 跳过）。新增覆盖：管理员 `scope=all` 汇总他人与匿名记录、`scope=self` 只算自己、普通用户 `scope=all` 403、非法 scope 400；历史按 model/clientType/success 单独及组合筛选、非法参数 400、无匹配空列表、筛选下分页与倒序；record-filters 匿名 401、仅当前账号去重模型与排序。
- 前端 Node 测试 13 项通过；`npm run build` 成功（仍提示部分产物超过 500 kB）。
- 浏览器人工冒烟未执行；本次未启动常驻前后端服务，也未操作开发账号库（后端测试使用 target 下测试库）。

### 遗留限制

- 顶部统计图表与历史筛选按本次决策不联动；普通用户暂无全站汇总，管理员历史列表仍仅显示自己记录。
- 筛选交互（清空、空结果、管理员范围切换的视觉表现）未做浏览器人工验收。
- 未执行 commit / push，按仓库约定需另行获得提交授权。

### 同日追加：统计范围切换与清除按钮修复

- 切换统计范围时立即进入加载状态。加载期间或请求失败时隐藏页首计数，避免把上次查询结果显示在新范围下。
- 历史筛选选项接口同时返回当前账号的未筛选总数。清除按钮使用这一总数，筛选为空时仍可清除账号的历史。删除成功后重置筛选并刷新图表、历史和筛选选项。
- 更新项目概览和 API 文档，说明管理员可查全站汇总，历史明细仍限于当前账号。
- 后端全量测试 53 项通过。扩展接口测试覆盖筛选结果为 0、未筛选总数为 3、其他账号的记录未计入。日志位于 `backend/target/statistics-review.log`。前端 13 项测试通过，Vite 生产构建成功并提示部分产物超过 500 kB。
- 本次未执行浏览器人工验收。后端测试使用独立测试数据库，测试进程随测试结束退出。

## 2026-11-30 追加：识别结果的人工判定与统计口径

- 识别结果页在结果摘要下方新增「识别结果是否正确？」两个按钮（正确 / 错误）。判定针对本次识别对应的历史记录，可重复点击修改；历史未保存（`historySaved=false`）时按钮禁用并提示无法判定。数字串与实时数字串结果按整串判定一次。
- 数据层：`recognition_record` 增加可空 `verified`（1 正确 / 0 错误）与 `verified_at`，新库建表、旧库通过 `RecognitionVerificationMigration` 幂等补列并建索引；原 `success`（提交是否成功）语义不变，人工判定单独记录。
- 接口：`POST /api/recognition/records/{id}/verify` 仅允许操作自己的记录（他人/不存在 404），识别失败的记录 409，参数缺失 400，未登录 401；成功返回 `{id, verified}`。`predict`、`predict-sequence`、`predict-ordered` 的响应新增 `recordId` 供前端判定；`GET /records` 每项新增 `verified`。
- 统计：`/api/statistics/summary` 新增 `verifiedCorrect`、`verifiedIncorrect`、`unverified`、`verifiedCorrectTrend`、`verifiedIncorrectTrend`（按识别发生日、近 7 天、跟随 scope）。统计页新增第五个口径「人工判定」：四格 KPI（正确 / 错误 / 未判定 / 人工正确率）与正确/错误双线趋势；识别历史表新增「人工判定」列。原「识别次数」的成功/失败与「人工判定」并列展示，避免把提交失败和识别错误混为一谈。
- 验证：后端全量 71 项通过，新增人工判定接口用例（401/400/404/409、重复修改、列表回读）与统计断言；前端 Vite 生产构建成功。隔离环境（Python 18000、Spring 18080、Vite 5174）实测：上传 28×28 示例图 → 识别 → 点「正确」→ 统计页「人工判定」显示正确 1 / 错误 0 / 未判定 0 / 正确率 100% 与趋势图；截图核对后停止本次 4 个进程并清理临时目录。
- 边界：只统计当前 7 天窗口内识别、且由 PC 端判定的结果；Android 端未加入判定入口；判定不回溯修改历史 `success`，也不影响既有「成功率」等提交口径。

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

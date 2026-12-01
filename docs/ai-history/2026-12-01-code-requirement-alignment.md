# 代码—需求—设计—测试对齐（2026-12-01）

## 任务目标

按当前代码和用户 2026-12-01 的需求修改清单，统一需求规格、系统设计、软件测试报告、软件测试大纲与代码，做到逐条对应、不保留代码中不存在的需求。范围只包括当前 PC 管理端、Spring Boot、FastAPI 模型服务、SQLite 和 Android 客户端；不做 MySQL 迁移、游客/审计/发布停用/校验和等未接受能力。

## 需求基线

保留原 FR 编号，删除 7 条旧需求，不重新编号：

| 删除编号 | 原名称 | 原因 |
| --- | --- | --- |
| FR-USR-04 | 游客试用 | 取消游客身份与每日配额，只保留 USER / ADMIN |
| FR-USR-08 | 操作审计 | 当前代码没有 audit_log、AuditService 或审计接口 |
| FR-MOD-04 | 模型迭代版本链 | 训练支持微调，但 model 表没有 parent_model_id |
| FR-MOD-06 | 发布与停用 | 当前模型没有发布/停用状态机与接口 |
| FR-MOD-10 | 权重完整性 | 只校验权重存在/可加载，没有 SHA-256 |
| FR-REC-07 | 游客限制 | 游客身份已取消 |
| FR-REC-10 | 模型测试 | 识别页没有临时模型测试；切换会改变当前账号绑定 |

最终为 **48 条 FR、138 条功能原子用例行**：用户与权限 7、使用统计 6、模型管理 7、模型训练 15、数字识别 8、客户端 5。测试用例编号直接使用 FR 编号后缀，删除编号保留空号，例如 FR-USR-05 对应 TC-USR-05。

## 代码修改

- 初始管理员：新增 `InitialAdminMigration`，空库首次启动创建默认管理员并 BCrypt 保存；已有 ADMIN 时跳过；用户名/密码可由 `INITIAL_ADMIN_USERNAME` / `INITIAL_ADMIN_PASSWORD` 覆盖。`DatabaseConfig` 注册迁移，`application.properties` 增加默认配置。
- 个人资料：新增 `PUT /api/auth/profile`（昵称，≤32 字符，可清空），`AuthService.updateProfile`、`UserRepository.updateNickname`，Profile 页面支持查看和修改昵称。
- 统计质量：`StatisticsService.Summary` 增加 `lowConfidenceCount`（success=1 且 confidence<0.4）；管理概览增加 recognitionTotal、successCount、failureCount、successRate、verifiedCorrect、verifiedIncorrect、verifiedRate、lowConfidenceCount。
- 统计导出：新增 `frontend/src/utils/statistics-export.js`，统计页管理员可导出当前 scope 的 UTF-8 BOM CSV；不新增后端导出接口。
- 模型列表筛选：Models 页支持名称/标识/架构/实验/数据集关键字和 active 状态筛选。
- 训练 ETA：`JobManager.report` 写入 `etaSeconds`（已完成轮次平均耗时 × 剩余轮次），暂停/结束/失败时清空或置 0；Monitor 页显示“预计剩余”。
- 服务器资源：新增 `GET /api/system/resources`，返回 CPU、内存已用/总量和使用率；平台不可读时字段为 null，页面显示“不可用”。
- 训练日志下载：Monitor 日志页增加“下载日志”，把当前日志保存为 UTF-8 文本。
- 训练历史筛选：Monitor 页支持任务/数据集关键字和在线任务状态筛选。
- 低置信度提示：Recognition 页在 confidence<0.4 时显示警告，并保留“正确/错误”人工判定。
- 另：`DB-05` 人工判定迁移与 `verified` 字段、`FR-MOD-03` 训练快照、`FR-TRN-01` 自定义数据集等现有能力补入文档与用例。

## 文档修改

- `docs/手写数字识别系统 需求规格说明书.docx`：18 页；按 48 条 FR 重写，保留/重绘系统上下文图、0 层 DFD、系统总体用例图、系统运行总流程图；不写需求修改过程或删除项。
- `docs/手写数字识别系统-系统设计说明书.docx`：22 页；按当前代码重写，保留/重绘总体架构图、领域模型类图、训练任务状态图、单字识别时序图、PC 页面结构图；删除 MySQL、游客、审计、发布停用、校验和、版本链等未落地内容。
- `docs/手写数字识别系统-软件测试报告.docx` 和 `-定稿.docx`：36 页；第 7 章 48 个三级标题、138 条原子用例行（只合并第一列用例编号）；第 8—11 章单元/接口/验收/非功能；第 12 章汇总；第 13 章评估。
- `docs/手写数字识别系统-软件测试大纲.docx`：10 页；只列 48 条 FR 的输入、预期与优先级，不含实际结果；按模块分块并合并用例编号。
- 四份正式文档均删除了“本次需求变更/本次对齐说明/删除的旧需求/按某文档保持一致”等过程痕迹，保持独立；需求—实现—验证关系仅通过各文档内部的编号与表格体现。
- 最终统计：47 条通过、1 条部分通过（CLI-04 未逐页留证）、0 条未实现；主路径 48/48。

## 实际测试与结果

- **Spring Boot**：在本轮代码副本上执行 `mvn -Daether.syncContext.named.factory=noop test`，75 项全部通过，0 失败。新增覆盖：默认管理员登录、昵称修改、低质样本计数、资源接口；原有认证、RBAC、模型、训练、识别、统计、迁移用例全部通过。
- **Vue 前端**：`node tests/*.test.js` 直接执行 37 项全部通过（包含新增统计 CSV 导出 2 项）；`npm run build` 在完全权限下构建成功，存在 >500 kB chunk 警告。
- **Python 模型服务**：ETA 辅助函数 `seconds_since` 实测返回 10 秒（10 秒前时间戳），断言通过。完整 `test_training_jobs.py` 在 Windows 当前环境超过 5 分钟未返回（真实训练用例），本轮未完成全量重跑；测试报告沿用 2026-11-30 的 Python 54 项基线（53 通过、1 跳过），并在正文明确标注“未在本轮全量重跑”。
- **Android**：沿用 2026-11-30 的 JVM 6 项与模拟器 8 项基线，本轮未重跑真机/模拟器。
- **文档验证**：四份 Word 文档均在 Word 中更新目录域；报告对跨页表单执行 `fill_gaps`，12-1/11-3 单行跨页已修复；抽查封面、目录、功能用例表、统计汇总、评估和附录，未发现乱码、表头错位或截图越界。
- **页数**：需求 18 页、设计 22 页、报告 36 页、大纲 10 页。
- **数据库位置排查**：`backend/data/hdr-users.db` 当前为空；`release/HDRSystem-win64/backend/data/hdr-users.db` 中仍有 `lyc`，且启动器把工作目录设为 `release/.../backend`；原发布包 JAR 为 2026-11-29 构建，不包含初始管理员迁移。删除源码目录的数据库不会影响发布包实际使用的数据库，旧 JAR 也不会创建默认管理员。已用当前后端重新构建 `hdr-backend.jar` 并覆盖两个发布目录；用空库启动新 JAR 验证得到 `admin/ADMIN`，密码哈希以 `$2` 开头。

## 遗留问题

- 报告第 31—33 页截图沿用 2026-11-29 基线；新增筛选、导出、ETA、资源、日志下载、0.4 阈值通过自动化与浏览器检查验证，未重新逐页截图。
- CLI-04 仍为部分通过：主要页面具备加载/空态/错误/重试，但未逐页留证，个别页面重试入口不统一。
- Python 完整训练任务回归、Android 模拟器/真机、Chrome、持续压测、10 万条统计和首屏/训练耗时未在本轮执行；报告第 11 章按“未验证/部分通过”记录。
- 默认管理员仅用于首次启动；部署应通过环境变量覆盖默认密码，首次登录后改密。该安全提示已写入需求与设计。
- 报告中的 `-定稿.docx` 为同一内容的副本；原 `手写数字识别系统-软件测试报告.docx` 已同步保存。

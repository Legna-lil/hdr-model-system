# AI 开发历史

## 目录用途

本目录保存相对独立的 AI 开发任务记录，便于追溯任务目标、实际改动、验证结果和遗留问题。记录是开发过程说明，不替代源代码、测试报告或项目公共使用文档。

## 文件命名

使用 **YYYY-MM-DD-任务名称.md**，日期按任务完成时的本地日期，任务名称简短且可辨识。例如 2026-10-28-phase1-scaffold.md。同日不同任务使用不同名称。

## 历史任务索引

| 日期 | 任务 | 记录 |
| --- | --- | --- |
| 2026-12-16 | 缺失交付文档补齐（格式说明、项目计划、源代码清单、总结、进展报告、绩效模板）与最终验收 PPT 修订 | [final-deliverables](2026-12-16-final-deliverables.md) |
| 2026-12-06 | 本地/服务器部署支持与部署说明书重写（Android 原生客户端，不再涉及手机网页） | [server-deployment](2026-12-06-server-deployment.md) |
| 2026-12-01 | 代码—需求—设计—测试对齐（48 条 FR、删除 7 条旧需求） | [code-requirement-alignment](2026-12-01-code-requirement-alignment.md) |
| 2026-11-30 | 测试报告重构（需求—设计—测试逐条对应）与测试大纲 | [test-report-restructure](2026-11-30-test-report-restructure.md) |
| 2026-11-23 | 在线训练暂停/断点恢复与基于已有模型的微调 | [training-pause-resume](2026-11-23-training-pause-resume-finetune.md) |
| 2026-11-17 | 数字串识别、平均置信度、真实统计与界面调整 | [number-sequence](2026-11-17-number-sequence.md) |
| 2026-11-11 | 识别历史落库与查询 | [recognition-history](2026-11-11-recognition-history.md) |
| 2026-11-08 | 中期答辩 PPT 改为浅蓝配色（仅视觉风格） | [midterm-deck-restyle](2026-11-08-midterm-deck-restyle.md) |
| 2026-11-07 | PC 管理端界面重构：索引卡设计系统、统一排版与任务选择式监控 | [ui-redesign](2026-11-07-ui-redesign.md) |
| 2026-11-04～11-05 | 注册登录、鉴权、个人中心、改密及账号实体删除 | [auth-and-account](2026-11-05-auth-and-account.md) |
| 2026-11-05 | Kotlin/Compose手机端：手写识别、账号与服务设置 | [android-client](2026-11-05-android-client.md) |
| 2026-11-05 | 真实在线训练、任务监控/取消、模型登记与归属隔离 | [online-training](2026-11-05-online-training.md) |
| 2026-10-28 | 第一阶段 PC 管理后台框架与本地联调 | [phase1-scaffold](2026-10-28-phase1-scaffold.md) |
| 2026-10-28 | LeNet 整合、Conda/PyCharm 与阶段 C 真实历史接入 | [model-integration](2026-10-28-model-integration.md) |
| 2026-10-29 | 阶段 D0：数据集/模型注册、统一训练配置与扩展指南 | [training-extensibility](2026-10-29-training-extensibility.md) |
| 2026-11-04 | 用户管理接入本地 SQLite 数据库 | [users-sqlite](2026-11-04-users-sqlite.md) |

## 记录内容要求

按功能主题组织历史。先检查是否已有相关记录：同一功能的修复/扩展追加独立小节，不按每次对话新建；新主题才新增Markdown并登记索引。每份记录至少包含：

1. 任务目标、范围与技术栈。
2. 实际修改内容、主要文件及新增依赖。
3. 实际执行的测试、命令、结果和证据位置；区分自动化测试与人工验证。
4. 未执行或无法完成的验证，以及原因；不把计划验收写成已经通过。
5. 遗留问题、未完成功能及下一步方向。

只记录可核实的事实；引用旧开发记录时注明来源和时间，不复制完整 AI 对话。演示数据必须标明为人工编写，不能当作真实实验结果。必要的事实更正应注明更正原因，后续进展优先在同主题追加；归并旧记录须保留原日期和验证事实，标明已废止的策略，更新引用后移除重复文件。

不记录密码、Token、API Key 等敏感信息。历史 Markdown 纳入正常 Git 版本管理；缓存、临时文件和构建产物不作为历史附件提交。

根目录 README 保留项目原始说明，不追加 AI 工作日志。只有公共使用方法、技术栈或目录结构等发生实质变化时才考虑更新，并说明原因。具体约定见 [AGENTS.md](../../AGENTS.md)。

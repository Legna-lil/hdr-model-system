# 模型在线训练

日期：2026-11-05。工作说明书 `手写数字识别项目.docx` 只读参考，不修改；文档强调训练配置、过程可视化、模型保存，以及独立的模型切换。本次实现在线训练闭环，模型动态切换不自动执行。

## 目标与实施步骤

1. 复用原 Trainer/CLI 与 Python 唯一训练配置，增加单任务执行、完整 Epoch 指标、取消、任务持久化和重启中断恢复；通过受控状态测试及真实小样本训练验证。
2. Java 新增登录后提交/查询/取消接口，使用当前身份记录归属；普通用户仅管理自己的任务，管理员可管理全部任务。Vue 训练页提交，监控页轮询进度/图表/日志。
3. 完成后的模型进入真实元信息列表，始终保留旧模型推理；运行完整回归及三服务真实训练联调，记录实际结果、清理本次服务并核对哈希。

## 已实施的设计

- Python JobManager 使用一个训练线程，正运行时新提交返回409；不使用消息队列或外部服务。任务位于独立 `runs/online/train_<UUID>/`，名称仅展示，绝不覆盖 lenet_mnist。
- state.json 临时文件写入后原子替换；包含真实身份、参数、状态、时间、指标与日志，支持取消和服务重启后标记中断。首次访问任务接口初始化管理器，以文件锁防止两个服务同时管理一个训练目录。
- Trainer 增加可选 Epoch 回调与批次间停止检查，不改变网络和优化算法；CLI 原参数保留。在线训练明确使用 CPU、本地数据且禁止自动下载。
- 增加 FastAPI `/training/jobs`、任务详情、取消路由；Java 对应 `/api/training/jobs`，ownerId/ownerName 由后端认证身份提供。Java 按原始 JSON 参数透传给 Python 校验，避免整数参数被先行截断。
- Vue 训练页可真实提交，监控组件 TrainingJobs 每2秒轮询，显示状态、真实Epoch曲线、配置、日志和取消入口。历史实验区保留。
- 已完成任务通过只读 state.json 发现并加入实验/模型列表，未完成或失败任务不列为可用模型。当前推理权重仍为原 best_model.pth。

## 实际测试与联调结果

- Python：现有 Conda Python 执行 unittest discover，37项，36通过、1项因 Windows 符号链接权限跳过。包含任务冲突/取消/失败/重启恢复、非法参数、模拟 Windows 原子替换共享冲突，以及临时64样本集真实2轮训练及模型登记。日志 model-service/.runtime/online-python-tests.log。
- Java：在 backend 执行 `./mvnw.cmd -o -B -ntp -Dmaven.repo.local=target/local-maven/repository -DargLine=-Djdk.net.unixdomain.tmpdir=. test`，25项全部通过，包含新任务接口、归属隔离与旧模型/历史入口过滤；日志 backend/target/online-full-tests.log。MAVEN_USER_HOME 使用 backend/target/local-maven，未改用户 Maven 配置。
- 前端：在 frontend 执行 `node --test tests/*.test.js`，7项全部通过；最终 `npm run build` 通过。构建提示部分包大于500 kB，尚未专门优化体积。
- 实际启动隔离端口 Python18000、Java18080、Vite15173，Java使用 target/online-e2e-users.db，训练产物使用 model-service/.runtime/online-e2e-jobs，不操作真实账号数据库。用浏览器登录隔离账号，经 Vue→Axios→Proxy→Java→Python 提交完整 MNIST（60000训练/10000测试）CPU单轮真实训练，任务完成，Test Accuracy **97.17%**、Test Loss约0.096772。任务 train_71dbbe8de95045dba799be21b1dba077 的状态、曲线、日志、配置及模型详情均有实际数据，成功产物包含4个权重/checkpoint文件。此数字不是网页自然手写准确率。
- 浏览器另提交2轮任务 train_13a458ebb4f047dc9fa7208400ee5110 并点击取消，实际状态 CANCELLED。上述训练流程浏览器检查未见控制台错误。
- 最终HTTP回归：其他普通用户访问任务详情及历史详情均403，普通用户模型列表不包含他人的在线模型（仅原模型1项），提交者可见2项。原50轮历史各指标逐项匹配，原模型仍活跃，真实测试图片识别为7；证据 online-final-permissions.json、online-regression-http.log、online-e2e-result.json 均在 model-service/.runtime/。
- 最后修改全局提示时触发现有 Layout→Router→Layout 循环引用导致 HMR 初始化错误。Router 对 Layout 改为延迟导入解除此循环，最终生产构建再次通过；此最后一行改动后未重新进行浏览器热更新操作，不能声称已专项复测HMR。
- model-service/.runtime/online-final-hashes.json 核对12个原数据、配置、lenet_mnist实验文件及工作说明书，全部SHA-256不变。工作说明书只读，Conda未安装/升级/删除依赖，npm/Maven无新增依赖，Git忽略规则未改。
- 本次两轮启动服务均通过原终端退出。最终按PID、创建时间核对本次进程为空；8000/8080/5173及隔离端口18000/18080/15173均无监听。最终证据 online-final-cleanup.json，未关闭用户进程。

## 复核与修正

- 新任务端点鉴权之外，旧历史/模型/概览端点同样按归属过滤，避免通过旧接口读取其他用户的新训练；管理员可查看全部，原无归属历史共享只读。新增回归先复现泄漏，再验证修复。
- Windows并发读state.json可能短暂阻止原子替换，增加有界重试（10次、每次20ms）；模拟前两次PermissionError测试先失败再通过。永久写入失败不会被伪造为成功。
- 前端轮询卸载时停止，阻止并发重复刷新；后台报错或超时给出真实提示，不用演示数据替代。

## 使用与文件位置

1. PyCharm 使用已有 `D:\miniconda3\envs\hdr-model\python.exe`，工作目录model-service，运行main.py（8000）；仅启动一个实例，不用reload或多worker。
2. IntelliJ运行BackendApplication（8080），WebStorm在frontend运行npm run dev（5173）。先Python，再Java，最后前端。
3. 登录后进入模型训练，选择本地可用数据/模型，初次建议Epoch=1，提交后自动进入监控。进度按已完成Epoch计算，首轮无曲线属正常；可取消，等待当前批次结束。
4. 正式任务在 model-service/runs/online/train_<UUID>/：state.json、config.yaml、history.json、权重与训练日志。成功后模型管理刷新可见，新模型不会自动激活；实验名不作为目录名，避免覆盖旧实验。运行产物按需备份，不应全部提交Git。本次验证产物留在被忽略的.runtime以便核查，不出现在正式列表。

主要新增：Python api/training_jobs.py及任务测试；Java TrainingController/TrainingService/TrainingData及接口测试；Vue TrainingJobs.vue。调整原Trainer回调与停止检查、本地数据禁止下载开关、实验发现/归属过滤、训练页与监控页/API封装。同步README、PROJECT_OVERVIEW、Python README、接口文档、数据集扩展指南及本历史索引。

## 遗留限制与下一步

- 目前正式支持MNIST+LeNet、CPU单任务；不支持排队、多worker、GPU调度、在线断点续训、模型上传/动态激活、多数据集实装。服务重启将未完成任务标记失败，可重新提交。
- 模型推理仍使用原best_model.pth；建议下一阶段实现带兼容性校验和失败回滚的管理员模型切换，再扩展真实数据集。识别统计仍为演示数据，未做训练/模型数据库迁移。
- Python内部任务接口信任Java身份，只绑定回环地址，不可绕过Java直接暴露公网。目录内容应视为本地可信运行产物。
- 未执行commit、push、merge、reset；未修改只读工作说明书。

## 2026-11-18 追加：训练时设置模型名称

- PC 训练表单新增可选 `modelName`，独立于 `experimentName`，通过统一训练约束校验。名称随任务参数保存并写入 `config.yaml` 的 `model.display_name`，模型管理和 PC 识别的选择器展示该名称。留空沿用架构名，模型 ID 和目录仍由系统生成。
- 新增名称合法性断言，并用现有小样本真实训练用例核对名称从请求传到任务配置和模型目录。第一次 Python 全量测试还发现旧测试将已删除产物误当成可用模型。调整断言后，同时检查被删模型返回 404 和仍可用模型可加载。
- Java 专项 API 测试 9 项通过，前端 13 项既有单元测试与生产构建通过。未启动正式 EMNIST 训练或执行浏览器人工提交。
- Python 全量 43 项通过、1 项跳过，日志位于 `model-service/.runtime/model-name-tests.log`。Java 日志位于 `backend/target/model-name-tests.log`。

## 2026-11-18 追加：PC 识别页显示模型名称

- 模型目录为截图中的三条既有模型记录提供名称 `lenet-mnist-001`、`lenet-mnist-002` 和 `lenet-emnist-v1`。名称通过原模型 ID 匹配，模型切换、推理和历史关联继续使用原 ID。新训练模型沿用表单填写的名称。
- PC 识别页的当前模型、下拉列表、切换确认和识别结果显示模型名称。已有实验配置和模型权重无需迁移。
- 新增回归用例先复现名称不符，再验证修复。实测 Python `/models` 返回三个指定名称，三个原 ID 的 `/ready` 均成功加载权重。Python 测试 44 项通过、1 项因 Windows 符号链接权限跳过。前端 13 项测试和生产构建通过。未做浏览器实点验证。

## 2026-11-19 追加：训练页实验名称默认留空

- PC 训练表单初始化时将实验名称留空。用户仍可填写，留空提交时沿用系统生成的任务名称。
- 前端 14 项测试和生产构建通过，未进行浏览器实点验证。

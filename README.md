# hdr-model-system
A software system combining hand-written digit recognition with model management and training supervising.

## 本地开发

项目包含 Vue 管理后台、Spring Boot API，以及 Python 推理与在线训练服务。数字识别调用真实 LeNet；训练监控、模型信息及概览读取真实任务/实验文件，用户读取本地 SQLite，识别统计仍为演示数据。管理功能需要登录，用户列表仅管理员可访问；已支持在线提交、监控、取消及保存模型，模型动态切换尚未接入。

- frontend/：Vue 3、Vite、JavaScript、Element Plus、ECharts。
- backend/：Java 21、Spring Boot 4.1.2、Maven Wrapper。
- model-service/：Python 3.11/3.12、PyTorch、FastAPI；保留原训练代码和实验文件。
- docs/ai-history/：独立开发任务的历史记录与验证结果。

首次使用先访问 `/register` 注册，再登录。注册账号固定为 USER，无默认管理员。需要管理员时，由项目维护者在 IDEA Database 中连接自己的 `backend/data/hdr-users.db`，为已确认的账号执行参数化 SQL：`UPDATE sys_user SET role='ADMIN', updated_at=CURRENT_TIMESTAMP WHERE username=:username AND deleted=0;`，将 `:username` 绑定到该账号；不要向普通用户提供角色修改入口。

默认 JWT 有效期为 24 小时。可通过 `JWT_SECRET` 配置私有随机签名密钥，不要提交密钥；未设置时服务每次启动生成随机密钥，重启后需要重新登录。前端只持久化 token，并通过 `/api/auth/me` 恢复身份；退出清除本机登录状态，当前没有服务端 token 撤销列表。已有登录状态在本次升级后应重新登录。

登录后点击顶栏「个人中心」（`/profile`）可查看账号信息并修改自己的密码，需要填写原密码、新密码和确认新密码。新密码沿用注册规则且不能与原密码相同；修改成功后，该账号此前签发的 token 全部失效，需用新密码重新登录。此次增加密码状态绑定后，升级前的旧 token 也需要重新登录，账号角色不受影响。

Python 使用独立 Conda 环境（本项目验证位置为 D:\miniconda3\envs\hdr-model），不使用项目内 .venv。首次配置示例：

~~~powershell
conda create -p D:\miniconda3\envs\hdr-model python=3.12 pip -y
conda activate D:\miniconda3\envs\hdr-model
python -m pip install torch==2.6.0 torchvision==0.21.0 --index-url https://download.pytorch.org/whl/cpu
# 切换至 model-service 目录后注册包及其余依赖
python -m pip install -e ".[test]"
~~~

已有上述环境时只需激活，不要重复创建。以下 Python 命令均在已激活的环境中执行。实际验证版本和完整测试记录见 docs/ai-history/2026-10-28-model-integration.md。

按以下顺序在三个终端启动服务：

~~~powershell
# 终端 1：model-service
python -m uvicorn api.main:app --host 127.0.0.1 --port 8000

# 终端 2：backend（也可在 IntelliJ IDEA 运行 BackendApplication）
.\mvnw.cmd spring-boot:run

# 终端 3：frontend（WebStorm 终端）
npm install
npm run dev
~~~

访问 http://localhost:5173/recognition；健康检查分别为 http://127.0.0.1:8000/health 和 http://localhost:8080/api/health。前端只调用 Spring Boot，由其转发图片至 Python。可通过环境变量 MODEL_SERVICE_URL 修改 Python 服务地址，默认 http://127.0.0.1:8000。

后端首次启动会自动按 docs/database-and-api-design.md 初始化 sys_user、model、recognition_record 三张表（SQLite 等价结构），数据库文件位于 backend/data/hdr-users.db（该目录已加入 Git 忽略）。可在 IntelliJ IDEA 的 Database 工具窗口用 SQLite 驱动直接打开该文件查看数据。

若特定 Windows 环境运行 Java 时出现回环套接字错误，可在 IDEA 的 VM options 添加 -Djdk.net.unixdomain.tmpdir=.，Working directory 设为 backend。

~~~powershell
# model-service：评估现有权重，不重新训练、不覆盖实验文件
python scripts/verify_model.py
# model-service：推理与接口测试
python -m unittest discover -s tests -v
# backend
.\mvnw.cmd test
# frontend
npm run build
~~~

模型使用 runs/lenet_mnist/config.yaml 对应的归一化参数。网页手写表现应独立验收，不能直接套用 MNIST 测试准确率。开发与验证详情见 [AI 历史索引](docs/ai-history/README.md)。

训练配置页通过 Python 获取注册选项、默认参数和兼容关系，目前支持 MNIST + LeNet。登录后设置 Epoch 等参数并点击「启动训练」，在监控页查看真实状态、曲线和日志，可申请取消。默认 50 Epoch，首次试用建议按需求设为 1；本机 CPU 训练可能持续数分钟或更久。团队扩展数据集参阅 [数据集接入指南](docs/guides/adding-datasets.md)。

同一模型服务只运行一个训练任务，忙时新提交返回 409。新任务保存到 `model-service/runs/online/train_<UUID>/`，含 state.json、config.yaml、history.json/csv、权重与 checkpoint，不覆盖原 lenet_mnist，也不自动替换当前识别模型。普通用户只看到自己的在线任务/模型，管理员可管理全部；原无归属的历史模型保持共享只读。完成模型会出现在模型管理中，切换功能仍未实现。

Python 请只运行一个 Uvicorn worker，训练期间不要启用自动 reload。取消在批次间生效，关闭服务会等待正在运行的任务安全结束取消；服务异常退出后，首次访问任务接口会将未完成任务标记为中断，不自动续训。任务记录与产物需要自行备份，不要当作缓存删除或自动提交到 Git。本次没有调整忽略规则。

运行 HTTP 联调脚本前先登录，把本次 token 临时放入 `HDR_API_TOKEN`；可用 `HDR_API_BASE` 覆盖默认 `http://127.0.0.1:5173/api` 以验证隔离服务，避免在脚本中写入账号密码或 token。

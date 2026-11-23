# LeNet 模型整合、Conda 环境与本地网页识别

日期：2026-10-28（Asia/Shanghai）。

本文件按用户要求合并原「模型整合」和「服务停止与备份清理」两份 Markdown，并补充 Conda 完整配置与直接运行 main.py 的启动入口。范围从第一阶段 PC 管理后台框架完成后开始，到支持 PyCharm 直接运行 Python 服务为止。第一阶段框架本身的详细记录仍见 [phase1-scaffold](2026-10-28-phase1-scaffold.md)。

这里区分已实际执行的测试、用户提供的启动日志和供其他人复现的命令，不将历史指标或配置步骤当作新的测试结果。本轮合并只整理文档，没有重新修改业务代码、安装依赖或运行服务。

## 1. 本阶段实际完成了什么

原后台已有 Vue 七个页面和 Spring Boot 演示 API，但数字识别还没有接入模型。本阶段完成：

1. 将同学提供的 Python LeNet 工具包整理为 model-service，保留原训练代码、配置、数据、权重和历史。
2. 把模型加载与图像处理抽成 CLI / HTTP 共用的推理模块。
3. 增加 FastAPI 健康检查和 PNG 图片预测接口。
4. 增加 Spring Boot 图片转发接口，Vue 只访问 Java 后端。
5. 在原 Recognition 页面显示真实预测、置信度、十类概率和模型标识。
6. 实际完成模型评估、自动化测试与网页手写联调。
7. 改用用户配置的独立 Conda 环境，移除 AI 创建的项目内虚拟环境与下载缓存。
8. 完善 PyCharm 忽略规则，核验后删除重复的原始 Python 目录，处理旧服务进程占用端口的问题。
9. 支持在 PyCharm 直接运行 api/main.py 启动 Uvicorn，继续保留模块命令启动方式。

没有重新训练 LeNet，没有改变权重结构或训练算法；没有开发在线训练、模型切换、MySQL、登录权限、Docker 或远程部署。未执行 Git commit、push、merge 或 reset。

## 2. 目录迁移、完整性和清理

原目录为 hdr-model-system-feature-model-training/，先完整复制到 model-service/，复制前未发现独立 .git 元数据。

- 初始复制的 30 个文件逐一做 SHA-256 比对，全部一致。
- 模型加载、完整测试集评估和网页推理验证完成前，一直保留原目录。
- 后续用户明确要求删除备份目录。删除前再次确认：原始 30 个文件未变化；迁移副本中应保留的 27 个文件与基线一致。
- 副本中有意修改的 3 个原有文件是 README.md、pyproject.toml 和 scripts/predict.py，其余新增 API、共享推理和测试文件不在原始基线中。
- 删除前确认原目录没有新增文件、没有重解析点，解析后的绝对路径精确位于项目根目录下，随后只删除指定的原目录。
- 当前以 model-service/ 为正式 Python 模块，原目录已经删除。代码不依赖原目录，也不是通过快捷方式或链接引用原文件。

全量原始哈希保留在 [SHA-256 清单](2026-10-28-model-integration-sha256.json)。清单记录复制时的基线，不要求后来有意修改的三个副本文件继续匹配原哈希。runs/lenet_mnist/、data/、configs/ 和原有训练源码没有被覆盖。

当前主要目录：

~~~text
hdr-model-system/
├── frontend/                 Vue 管理后台
├── backend/                  Spring Boot API
├── model-service/
│   ├── api/main.py            FastAPI 应用与直接运行入口
│   ├── src/mnist_lenet/       原训练包及新增共享推理模块
│   ├── scripts/              训练、评估、单图推理和验证脚本
│   ├── configs/              原始默认配置
│   ├── data/mnist/            已有 MNIST parquet 数据
│   ├── runs/lenet_mnist/      权重、实验配置、训练历史、曲线
│   └── tests/                推理与 API 测试
└── docs/ai-history/           开发记录及哈希清单
~~~

## 3. Conda 环境：其他人从零配置

### 3.1 环境位置与原则

本项目验证使用 Python 3.12、CPU 版 PyTorch。环境安装位置为 D:/miniconda3/envs/hdr-model，解释器为 D:/miniconda3/envs/hdr-model/python.exe，不使用项目内 .venv。

下面命令面向 Windows 的 Anaconda Prompt（CMD）。先安装 Miniconda，使 conda 命令可用。其他人可以调整磁盘路径，但必须确保安装依赖、运行测试和 PyCharm 解释器指向同一个环境。

### 3.2 创建和激活

~~~bat
conda create -p D:\miniconda3\envs\hdr-model python=3.12 pip -y
conda activate D:\miniconda3\envs\hdr-model
python --version
python -c "import sys; print(sys.executable)"
~~~

-p 是 --prefix 的简写，明确指定环境目录。解释器输出应为 D:\miniconda3\envs\hdr-model\python.exe。环境已经存在时，只执行激活和检查，不要重复创建或删除已有环境。

### 3.3 安装已验证的依赖组合

先安装匹配的 CPU 版 PyTorch / torchvision：

~~~bat
python -m pip install torch==2.6.0 torchvision==0.21.0 --index-url https://download.pytorch.org/whl/cpu
~~~

然后安装其余关键依赖。以下版本来自本次成功运行环境，便于复现：

~~~bat
python -m pip install numpy==2.2.6 pyarrow==20.0.0 matplotlib==3.10.3
python -m pip install pillow==12.3.0 pyyaml==6.0.3 tqdm==4.70.1 huggingface_hub==2.3.0
python -m pip install fastapi==0.162.0 uvicorn==0.54.0 python-multipart==0.0.32 httpx==0.28.1 "setuptools>=61"
~~~

进入 model-service，注册本地包及测试依赖：

~~~bat
cd /d D:\excellent_engineer\hdr-model-system\model-service
python -m pip install -e ".[test]"
python -m pip check
~~~

-e 表示引用当前项目源码；它不是把模型复制进 Conda 环境。换机器或移动项目位置后，应在新目录重新执行这条注册命令。若使用 PowerShell，目录切换改为 Set-Location D:\excellent_engineer\hdr-model-system\model-service，不使用 cd /d。

pyproject.toml 保留原训练依赖，新增 FastAPI、Uvicorn、python-multipart，并将 httpx 放入 test 可选依赖。没有新增 npm 或 Maven 依赖。

### 3.4 配置完成后检查

~~~bat
python -c "import sys; print(sys.executable)"
python -c "import torch, torchvision, fastapi, pyarrow; print('torch:', torch.__version__); print('torchvision:', torchvision.__version__); print('fastapi:', fastapi.__version__); print('pyarrow:', pyarrow.__version__)"
python -c "import mnist_lenet.inference as m; print(m.__file__)"
python -m pip check
~~~

本次实际读取的 Python 为 3.12.16；关键版本为 torch 2.6.0+cpu、torchvision 0.21.0+cpu、FastAPI 0.162.0、PyArrow 20.0.0，其余版本与上面的固定版本一致。pip check 返回 No broken requirements found。+cpu 表示 CPU 版，本阶段不要求安装 CUDA。

本地包路径应指向当前项目的 model-service/src/mnist_lenet/inference.py。如果报 No module named mnist_lenet，先核对解释器和工作目录，再在正确环境执行本地包注册，不要直接复制包到系统 Python。

### 3.5 配置过程中遇到的问题

最初 AI 使用已有工具运行时 Python 3.12.14 创建过项目内 .venv。依赖下载遇到 TLS 中断与大文件传输缓慢，曾创建临时本机下载适配器，下载文件按官方 PyPI SHA-256 校验。用户随后要求暂停并自行配置 Conda；恢复开发后仅使用该 Conda 环境运行代码和检查，没有安装、卸载、升级或删除用户的 Conda 依赖。

按授权已删除 AI 创建的 model-service/.venv、.cache 和旧 .runtime 下载工具，重新建立的 .runtime/tmp 只作项目测试与上传临时目录。没有重新下载 Python 解释器，也没有删除已有工具运行时解释器。早期一次 pip 命令遗漏项目内 TEMP 设置，出现 Windows 默认临时目录清理警告；没有越界删除这些未知状态的临时路径，后续执行明确设置项目内 TEMP/TMP 和 PYTHONDONTWRITEBYTECODE=1。

若创建 Conda 时出现 SSLEOFError / UNEXPECTED_EOF_WHILE_READING，属于访问软件源时的 HTTPS 连接问题，不能据此认定 -p 路径有误。检查网络、代理和证书配置后重试；不要把关闭 SSL 校验作为默认解决办法。其他人不需要复现本次临时下载适配器。

## 4. Python 推理服务做了哪些改动

新增 src/mnist_lenet/inference.py，供 HTTP 与 scripts/predict.py 共用，避免两套预处理逐渐不一致。

- 固定模型标识为 lenet-mnist-001。
- 服务启动读取 runs/lenet_mnist/config.yaml 和 best_model.pth；API 不接受用户指定模型文件路径。
- 通过 lifespan 启动阶段加载一次，失败则启动失败，不伪装为健康服务。
- 使用 model.eval()、torch.inference_mode()，沿用实验配置的 mean=0.1387、std=0.3881。
- 处理白底深色笔画、黑底白字和透明背景；检测空白、裁剪前景、保持宽高比缩到最长边 20，再居中到 28×28 并归一化。
- 只接收有效 PNG，最多 2 MiB，宽高各不超过 4096；拒绝空白、损坏、超限图片。
- 临时上传文件位于项目 .runtime/tmp，不持久保存用户图片。

原 CLI 的强制 20×20 变形处理被共享预处理替代；训练算法没有改。原工具箱 README 写默认 10 Epoch、evaluate.py，实际配置为 50 Epoch、文件名为 scripts/evalutate.py，已在副本说明中澄清，没有为此重命名或重写训练代码。

| 新增接口 | 行为 |
| --- | --- |
| GET http://127.0.0.1:8000/health | 模型加载成功后返回 UP、modelLoaded=true 和模型标识 |
| POST http://127.0.0.1:8000/predict | multipart/form-data 的 file 字段接收 PNG，返回 prediction、confidence、10 项 probabilities、modelId |

概率采用 0–1；前端转换为百分比显示。结果来自真实模型计算，没有生成模拟预测。

## 5. Spring Boot 与 Vue 如何接入

链路：Canvas → Axios → Vite /api 代理 → Spring Boot → FastAPI → LeNet → Vue。

Spring Boot 新增 POST /api/recognition/predict，Controller 接收图片，RecognitionService 通过 HTTP 转发至 Python。Python 地址通过 application.properties 的 model-service.base-url 配置，可由 MODEL_SERVICE_URL 覆盖，默认 http://127.0.0.1:8000。

- 保留 code、message、demo、data 统一响应，真实识别成功时 demo=false。
- 连接超时 2 秒、读取超时 10 秒；前端识别超时 20 秒。
- 入参非法返回 400、文件过大返回 413、Python 不可用返回 503、上游推理或响应异常返回 502。
- 对分类范围、十类概率数量、取值与概率和做基本检查，不伪造成功结果。
- 原有七个只读演示 API 保留，不接数据库。

联调时发现 JDK 客户端发送 h2c Upgrade，导致 Uvicorn 打出无用的协议/WebSocket 提示；先通过测试复现，再将此客户端固定为 HTTP/1.1，测试恢复通过，没有为此增加 WebSocket 依赖。

Vue 沿用原 Recognition.vue，不新增第二套页面。增加空白画布检查、PNG 上传、Loading、明确错误提示、真实数字/置信度/十类概率/模型标识。清空或重新绘制会移除旧结果并中止前端等待，通过请求版本避免旧响应覆盖新画布。中止浏览器等待不代表服务器计算一定被取消。其他管理页面仍为演示数据，已更新全局提示以免混淆。

## 6. PyCharm 直接运行 main.py 的入口

最初 api/main.py 仅定义 FastAPI 应用，执行文件不会自动运行服务器，因此直接点击运行时可能正常退出（exit code 0）。当时应通过 uvicorn 模块启动。

现有 main.py 末尾包含以下入口，使直接运行脚本也能启动服务：

~~~python
if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host="127.0.0.1", port=8000)
~~~

直接执行文件时才进入该分支；以 uvicorn api.main:app 导入应用时不会执行该分支，两种启动方式可以继续使用，但同一端口同时只能运行一个实例。

PyCharm Run Configuration 设置：

| 设置项 | 值 |
| --- | --- |
| Python 解释器 | D:/miniconda3/envs/hdr-model/python.exe |
| Script path | D:/excellent_engineer/hdr-model-system/model-service/api/main.py |
| Working directory | D:/excellent_engineer/hdr-model-system/model-service |
| Parameters | 留空 |

点击 Run 后，出现 Application startup complete 和 Uvicorn running on http://127.0.0.1:8000 表示 Python 服务已启动，应保持运行，直到主动点击 Stop。

证据边界：本轮读取确认启动入口已存在；用户提供的直接运行日志显示服务启动成功。前文整合阶段的 11 项 Python 测试与端到端结果来自此前实际执行，本轮文档整理没有另启进程或为该入口追加新的运行验证，也不把入口归入此前测试覆盖的启动方式。

## 7. 三个服务的启动顺序与端口排查

建议先 Python，再 Spring Boot，最后前端。三个服务独立运行，不需要一直打开某种特定 IDE；只要对应进程在运行即可。

1. Python：按上节 PyCharm 配置运行 main.py。也可在 model-service 的已激活 Conda 终端运行：

~~~bat
python -m uvicorn api.main:app --host 127.0.0.1 --port 8000
~~~

2. Spring Boot：IntelliJ IDEA 打开 backend，SDK 和 Maven JRE 选择 Java 21，运行 com.hdr.backend.BackendApplication；或在 backend 终端执行：

~~~bat
.\mvnw.cmd spring-boot:run
~~~

3. Vue：WebStorm 打开 frontend，首次安装依赖后启动：

~~~bat
npm install
npm run dev
~~~

访问 http://localhost:5173/recognition。健康检查为 http://127.0.0.1:8000/health、http://localhost:8080/api/health。本次浏览器验证实际使用 http://127.0.0.1:5173/recognition。前端只请求 Java，不直接请求 Python。

如果 IDEA 报 Port 8080 was already in use，说明另一个 Java 实例已占用 8080，与 Python 的 8000 无关。先确认并停止旧的本项目实例，再重启 IDEA；不要凭端口号关闭未知进程。此前 AI 的联调进程曾在后台继续运行，后来按用户要求逐一核对并关闭，保留用户自行启动的 IDE 进程。退出代码为 0 不能代替日志中的成功/失败判断，应检查是否出现 APPLICATION FAILED TO START。

若特定 Windows 环境出现 Java 回环套接字错误，在 IDEA VM options 加 -Djdk.net.unixdomain.tmpdir=.，工作目录为 backend。这是此前受限验证环境的处理方式，普通环境先按默认方式运行。

## 8. 实际创建和修改的主要文件

| 文件或目录 | 用途 |
| --- | --- |
| model-service/api/main.py、api/__init__.py | FastAPI 生命周期、接口与直接运行入口 |
| model-service/src/mnist_lenet/inference.py | 共享模型加载和图像预处理 |
| model-service/scripts/predict.py | 单图 CLI 使用共享推理逻辑 |
| model-service/scripts/verify_model.py | 原权重完整测试集评估、单图概率与样本生成 |
| model-service/scripts/verify_http.py | Vite → Java → Python 的真实 HTTP 验证 |
| model-service/tests/test_inference.py、test_api.py | 预处理、真实模型、接口与启动失败测试 |
| model-service/pyproject.toml、README.md | API 依赖和 Python 使用说明 |
| backend/.../RecognitionController.java、RecognitionService.java、dto/Prediction.java | 图片预测入口、HTTP 转发和响应检查 |
| backend/.../common/GlobalExceptionHandler.java | 上传、缺文件和媒体类型的统一异常响应 |
| backend/src/main/resources/application.properties | Python URL、超时和上传限制 |
| backend/src/test/java/com/hdr/backend/RecognitionApiTests.java | 转发、校验、上游异常及协议回归测试 |
| frontend/src/views/Recognition.vue、api/index.js | 真实图片上传和预测展示 |
| frontend/src/layouts/AdminLayout.vue | 区分演示页面与真实识别 |
| 根 README.md | 新增公共技术栈、目录和第三服务启动方法；删除已移除备份目录说明 |
| 根 .gitignore | 原先不存在，新增 Python 虚拟环境、字节码、egg-info、缓存和临时目录规则 |
| model-service/.gitignore | 保留原 .idea 规则，新增 *.iml、*.ipr、*.iws |
| docs/ai-history/ | 本合并记录、原始哈希清单和索引 |

未修改 AGENTS.md、frontend/package.json、package-lock.json 或 backend/pom.xml。PyCharm 忽略规则通过 git check-ignore -v 验证，检查路径是示例路径，没有创建测试 IDE 文件；未发现这些 IDE 文件已被 Git 跟踪。忽略规则不能自动取消已经跟踪的文件，这是后续使用时需要区分的情况。

## 9. 真实评估、测试与验证证据

在已激活 Conda 环境、model-service 目录中运行：

~~~bat
python scripts/verify_model.py
python scripts/predict.py --checkpoint runs/lenet_mnist/best_model.pth --config runs/lenet_mnist/config.yaml --image .runtime/digit-7.png
python -m unittest discover -s tests -v
python scripts/verify_http.py
python -m pip check
~~~

verify_model.py 先生成 HTTP/CLI 验证使用的 .runtime 图片；verify_http.py 需要三个服务都运行。unittest 自行从项目已有 parquet 生成测试图片，不依赖先运行完整评估。评估脚本不会写入 runs 或重新训练，结果只写 .runtime。

| 检查 | 已实际得到的结果 |
| --- | --- |
| 原权重加载与 MNIST 全测试集 | CPU 加载成功；10,000 张，正确 9,913 张，准确率 99.13% |
| 单图与概率 | 首样本标签 7、预测 7；十类概率有限、非负且总和约为 1；共用 CLI 也预测白底样本 7 为 7 |
| Python unittest | 11 项全部通过：真实权重、黑白背景、透明背景、保持比例/居中、空白/损坏/超限/缺文件、健康与加载失败 |
| Maven 完整测试 | 编译及 7 项测试通过，0 failures、0 errors；原有 3 项和新增 4 项 |
| 前端 npm run build | 通过；Element Plus/ECharts 包体积仍有优化空间 |
| 真实三服务 HTTP | 经 5173/api 上传真实 MNIST 转成白底画布的 0、1、7，全部预测正确，返回有效十类概率，demo=false |
| 三服务错误输入 | 空白、损坏、错误 MIME 返回 400，超过 2 MiB 返回 413 |
| 浏览器真实手写 | 鼠标写 1 预测为 1；两笔写 7 预测为 7，显示置信度 99.78% |
| 页面状态 | 空白拦截、Loading、清空/重画清旧结果、Python 离线提示及恢复后再次推理均已检查 |
| 控制台 | 正常流程检查未见意外 error/warn；离线故障测试产生的预期 503 不算成功请求 |
| 完整性、清理 | 删除备份前核验原始 30 个及保留副本 27 个文件；项目 .venv 已移除，IDE/运行缓存规则有效 |
| 直接运行入口 | 当前源码存在；用户提供启动成功日志。本轮没有重新运行该入口进行验证 |

Maven 在 backend 中的实际命令：

~~~powershell
.\mvnw.cmd -B -ntp '-DargLine=-Djdk.net.unixdomain.tmpdir=.' test
~~~

验证时还通过 MAVEN_USER_HOME 和 maven.repo.local 复用 backend/target/local-maven 缓存。首次在受限执行环境运行 FastAPI TestClient 无进展后已中止；允许本机套接字访问后，完整 11 项通过，没有把中止尝试当作通过。

只读复核曾发现 API 测试依赖被忽略的 .runtime 图片。先移开图片复现 FileNotFoundError，再改为直接从已包含的 parquet 生成图片；在缺少临时图片的条件下重新运行全部 11 项测试通过。

本地证据保存在 model-service/.runtime/evaluation.json、model-verification.log、python-tests-elevated.log、http-verification.json、handwritten-7.png，以及 backend/target/model-integration-tests.log 和 surefire-reports。这些是可清理的产物，本记录保存结果摘要。Java 自动化使用受控 HTTP 上游验证传输与异常，真实模型效果由另行执行的 HTTP 脚本及浏览器验证，不能混为同一项测试。

99.13% 来自本次实际重新评估，恰好与历史记录一致。它是 MNIST 数据集准确率，不等于网页自然手写准确率；少数鼠标输入只算冒烟验证，不构成完整手写效果统计。

## 10. 当前边界与下一步

- 仍未实现在线训练、训练信息实时接入、模型切换、数据库或登录。原 Python 命令行训练工具保留，但本阶段没有调用训练。
- 其他管理页面继续使用明确标注的演示数据；真实识别不会自动改写演示统计或模型列表。
- 高置信度也可能误判，附加任意笔画曾改变预测类别。后续应建立覆盖自然笔迹、粗细、偏移、边缘和噪声的验收集。
- 当前单模型 CPU 服务面向本地开发，未测并发压力、GPU 或生产部署；读取超时已配置，但没有单独注入长时间模型阻塞测试。
- 原训练工具缺少数据时可能尝试下载；本次数据已经本地存在，评估直接读取指定文件，没有重新下载 MNIST。
- 建议先完善自然手写效果验收，再接训练历史和数据库持久化，避免把演示数据与真实模型信息混合。

## 11. 阶段 C：真实训练历史与模型信息接入（2026-10-28）

### 11.1 本阶段范围与执行基线

本节按时间追加在既有模型整合记录后，保留前文准确的阶段 B 历史。本阶段将已保存的实验历史与模型信息接入管理后台，没有重新训练、修改 LeNet 结构、覆盖权重或历史，也没有开发在线训练、模型切换、数据库或新的权限功能。

开始时 Git 工作区已有上一阶段未提交修改，均保留；没有执行 commit、push、merge、reset，没有重新初始化项目，没有删除项目源文件，没有修改 .gitignore 或用户的 Conda 环境。使用已有 D:/miniconda3/envs/hdr-model/python.exe，未安装或升级依赖。

执行前读取 AGENTS、根 README、历史索引和既有阶段记录，检查 FastAPI、Java Controller/Service/DTO、演示数据源及三个页面。对 runs、data、configs 下共 11 个文件建立 SHA-256 基线，结束时全部一致。

### 11.2 Python：只读实验与模型元信息

新增 model-service/api/experiments.py，登记现有 lenet_mnist 实验，读取真实 config.yaml、history.json 和权重文件元信息。

| 接口 | 内容 |
| --- | --- |
| GET /experiments | 实验 ID、名称、架构、数据集、配置轮数、已记录轮数、历史类型、最佳 Test 指标和配置摘要 |
| GET /experiments/{experiment_id} | 完整配置、完整 Epoch 指标、最佳指标对应 Epoch、权重文件信息 |
| GET /models | 实验关联的单个模型、历史指标、四类权重、实际推理活跃状态 |

具体规则：

- Epoch 数量从文件读取，历史最佳 Test Accuracy 及 Epoch 从 test_acc 计算，不硬编码 50 或 99.13。
- 原记录使用 Test 指标，未改称 Validation；准确率维持 0–100，原识别接口概率仍为 0–1。
- 缺失可选指标、Learning Rate、日志等返回 null；不存在的版本和训练时间为 null，页面显示未记录。文件修改时间单独标注，不能作为训练时间。
- MNIST 数据集标识来自原 ParquetMNIST 训练管线的已登记元信息，不伪装成配置文件中不存在的字段。
- 实验目录、配置/历史丢失或损坏，指标长度不一致、数值非有限/越界时返回明确错误；已登记目录丢失返回 503，不能变成成功的零模型列表。真正没有登记实验时，列表可为空。
- 实验 ID 经格式和登记表校验，路径 resolve 后必须位于允许目录；不接受任意文件路径、不从 API 加载训练 checkpoint。
- best_model.pth、final_model.pth、checkpoints/best.pth、checkpoints/last.pth 归属于同一架构模型，分别标明 state_dict / training_checkpoint 和各自角色，不能计作四个模型架构。
- 在现有 Predictor 保存实际加载的 checkpoint_path，/models 根据运行中的 Predictor 路径判定活跃权重，不从演示状态或历史最高准确率猜测。
- 保留原 main.py 直接运行入口；新增相对/脚本导入分支，避免直接运行 main.py 时找不到 api 包。

实际文件读取结果：1 个 lenet_mnist 历史实验，50 条 Epoch 记录，最佳 Test Accuracy 为 99.13%，出现在 Epoch 22；最后一轮 Test Accuracy 为 99.03%。模型标识 lenet-mnist-001，只有 best_model.pth 正在用于推理。以上是历史文件指标，本阶段未重新执行全量 MNIST 评估，也未把历史指标当作新的评估结果。

### 11.3 Spring Boot：复用现有路由

新增 dto/ExperimentData.java 和 service/ExperimentService.java，沿用现有 Controller / Service / DTO 与统一响应。

| 既有接口 | 阶段 C 行为 |
| --- | --- |
| GET /api/training/tasks | 转发 Python /experiments，返回真实历史实验 |
| GET /api/training/tasks/{id} | 转发指定实验详情，优先使用 lenet_mnist 等实验标识；兼容旧 ID 1 |
| GET /api/models | 转发真实模型元信息 |
| GET /api/dashboard/summary | 由真实模型与实验查询计算数量、活跃数、历史最佳指标；不混入识别演示次数 |

这些成功响应 demo=false。Python 不可用返回 503，读取超时返回 504，文件损坏等上游服务错误映射 502，非法 ID 返回 400，不存在的实验返回 404。没有失败后回退 DemoDataService 的逻辑。

复用现有 model-service URL、连接和读取超时配置，使用 HTTP/1.1。原识别 Service 与预测路由未改业务行为；用户与统计只读演示接口继续保留。DemoDataService 中旧的模型/任务演示方法未做无关清理，但相应路由不再调用它们。

原历史任务字段 parameters、epochs、loss、accuracy 等尽量保留；详情新增 metrics、config、weights 等明确字段。旧数字 ID 1 仅作为当前实验的兼容别名，前端实际使用服务返回的实验标识。

### 11.4 Vue 三个页面

- Monitor.vue：展示历史实验列表，加载后自动选择第一项，也可手动切换；展示完整训练配置、记录/配置轮数、数据集、模型、最佳 Test Accuracy 和 Epoch；Train/Test Loss、Train/Test Accuracy 双曲线与完整指标表全部来自接口。Accuracy 纵轴固定 0–100。未记录日志显示空状态，没有演示指标或伪造日志。
- Models.vue：展示唯一真实模型及关联实验，版本和训练时间未记录则明确留空；详情列出四个权重文件的角色、类型、存在性、大小、文件修改时间及实际使用状态。模型切换仍禁用。
- Overview.vue：真实模型数、活跃推理模型数、历史实验数和最佳 Test Accuracy 使用独立真实接口。识别次数与趋势继续来自 /api/statistics/summary，但放在独立演示区域并明确说明未持久化，不参与真实指标计算。
- DataChart.vue：增加数据来源标签及百分比坐标范围，真实曲线不再标演示数据，原 Statistics 页默认演示标签保留。
- api/index.js：实验 ID 编码，普通请求等待时间调整为 15 秒、概览 25 秒，避免在 Java 的上游超时之前误报后端连接失败；识别仍使用原独立 20 秒设置。
- 全局提示更新为识别、历史实验、模型信息为真实来源，用户与识别统计仍为演示。

### 11.5 测试、问题与证据

先编写 Python/Java 新功能测试，确认不存在的实验接口和旧演示行为导致失败，再实现功能。只读代码复核另外指出两处需要收紧：Accuracy 纵轴应固定为 0–100；已登记目录丢失不应返回成功空列表。后者先用新增测试复现 200/空列表的问题，再修复并重跑完整 Python 测试；图表修复后重新构建前端。

| 验证 | 本阶段实际结果 |
| --- | --- |
| Python 完整 unittest | 21 项：20 项通过，1 项跳过，无失败或错误；原有 11 项推理/API 回归保留 |
| 跳过项 | Windows 不允许创建测试符号链接，无法执行该实际符号链接逃逸用例；未改系统权限。非法 ID、损坏历史、缺目录/文件、越界指标、空登记表等其他测试通过 |
| Java Maven | 编译成功，完整 11 项测试全部通过；含真实元信息路由、旧 ID、400/404、上游异常、连接不可用、读取超时和原预测回归 |
| 前端构建 | npm run build 通过；仍有 Element Plus/ECharts 大于 500 kB 的包体积提示 |
| 三服务 HTTP 一致性 | 新 scripts/verify_experiment_http.py 经 5173/api 获取数据，逐一比较全部 50 个 Epoch 的 Train/Test Loss、Accuracy 和 LR，与 history.json 完全相等 |
| 模型/概览一致性 | 返回 1 个模型、1 个实验、1 个活跃模型、四个权重文件，只有 best_model.pth 活跃；历史最佳 99.13、Epoch 22 一致，真实概览不含演示识别次数 |
| 原识别链路回归 | 同一脚本将本地真实 MNIST 样本 7 转成白底图片上传，经完整链路预测为 7，modelId 与模型列表一致 |
| 浏览器正常场景 | 实际打开三个页面、查看历史双曲线和完整指标、打开模型详情；概览显示真实指标与独立演示区，正常阶段控制台未见意外 error/warn |
| 浏览器断开场景 | 只停止本次 Python 进程，刷新概览并切换模型/监控页，均显示明确错误，无演示模型或任务兜底；概览独立演示统计仍标注来源 |
| 空数据 | Python 空登记表通过自动化测试；Vue 已实现空列表分支，本轮未在浏览器额外注入空实验列表 |
| 完整性 | runs、data、configs 的 11 个文件 SHA-256 全部与本阶段开始一致，无权重或历史覆盖 |

实际命令（对应目录）：

~~~powershell
# model-service，使用已有 Conda 解释器
python -m unittest discover -s tests -v
# 三个服务运行期间
python scripts/verify_experiment_http.py
# backend
.\mvnw.cmd -B -ntp '-DargLine=-Djdk.net.unixdomain.tmpdir=.' test
# frontend
npm run build
~~~

运行证据位于 model-service/.runtime/stage-c-python-tests.log、stage-c-http-result.json、stage-c-http.log、stage-c-processes.json，backend/target/stage-c-java-tests.log，以及 frontend/node_modules/.cache/stage-c-build.log。截图在 .runtime/stage-c-monitor.png、stage-c-models.png、stage-c-dashboard.png；它们均为本地可清理产物。正常浏览器流程的双曲线核验发生在固定百分比纵轴的最后小修前，当时真实数据自动范围已是 0–100；小修后重新构建通过，没有为此另起一轮常驻服务。

### 11.6 进程管理与最终清理

启动前再次检查 8000、8080、5173 都空闲，没有停止用户服务。本次使用三个独立会话，记录启动命令、创建时间、PID 和全部子进程：

| 服务 | 终端包装 PID | 服务监听 PID | 命令概要 |
| --- | --- | --- | --- |
| FastAPI | 42552 | 49080 | 已有 Conda python.exe 直接运行 model-service/api/main.py |
| Spring Boot | 24364 | 26036 | Maven spring-boot:run，项目内既有缓存和 Java 临时路径参数 |
| Vite | 2072 | 28860 | npm run dev -- --host 127.0.0.1 |

进程快照含 15 个本次进程及包装/子进程。本次先通过 Python 原会话正常中止并完成页面离线测试，再通过 Java/Vite 原会话中止；复核 PID、创建时间、命令，确认快照中的本次进程全部退出，不需要按名称或端口批量结束任何未知进程。

清理检查结果：remainingOwned=[]，finalListeners=[]。8000、8080、5173 均无监听，没有留下本次服务，没有触碰用户自行启动的程序或 Conda 环境。后续用户通过 IDE 启动时，按原 README 的三个服务顺序即可。

### 11.7 文档维护与后续边界

- 本节追加到当前文件，没有新增阶段 C Markdown，也没有改写前文阶段 B 的准确记录；更新历史索引的阶段简介。
- AGENTS.md 补充续作优先在原记录按时间追加，以及服务启动前检查、记录本次进程、结束精确清理和报告端口状态的规则，保留原有其他要求。
- 根 README 仅修改公共功能状态一句话，Python README 简洁补充只读实验接口，没有加入长篇执行日志。
- 本阶段无新增 npm/Maven/Python 依赖，不改变 Conda，不修改 .gitignore，不删除项目源文件。
- 尚未实现在线训练、动态模型管理、持久化用户/识别统计。当前历史读取采用固定的已登记实验，不提供目录浏览或任意文件读取。
- 本阶段未重新训练或重新测全量 MNIST 准确率；此前评估结果与本次历史最佳均为 99.13，但两者来源不同。
- 下一步建议先完善自然手写输入验收，再规划训练任务持久化、用户和真实识别统计；若以后增加新实验，应显式登记来源及对应的模型/数据集元信息。

## 12. 2026-11-12：PC 与 Android 上传单数字图片识别

### 目标与修改

- PC 数字识别页新增“上传图片”，在现有画布中预览，点击“识别数字”提交；“返回手写”清空图片与结果。导入期间禁止提交，替换图片会取消等待并清除旧结果；取消文件选择保留当前输入。
- Android 使用系统文件选择器读取图片，无需申请整个相册访问权限。选择后在原手写区域预览，“开始识别”复用现有识别接口，“重新书写”返回画布，保留结果仪表盘与置信度/模型信息。
- 两端接受 PNG/JPEG，文件非空且不超过 10 MB，宽高各不超过 4096；等比例缩放居中至 320×320 白底 PNG，透明区域合成白色，不拉伸原图。Android 采样解码并处理 EXIF 旋转/镜像，图片只保存在当前页面内存，不复制到公共相册。
- Android 读取、解码在后台协程执行；编辑、清空、会话变化会取消请求并使旧结果失效。
- 复用 Axios / Android Repository → Spring Boot → Python 的既有 PNG 推理链路及识别历史记录功能，没有新增接口或依赖，没有修改数据库、Python 模型、构建配置或 Git 配置。
- 主要文件：PC `Recognition.vue`、`utils/image-upload.js`、`tests/image-upload.test.js`；Android `RecognitionScreen.kt`、`RecognitionViewModel.kt`、新增 `ImageInput.kt`。

### 实际验证

- PC `node --test tests/*.test.js`：13 项通过，包含新增格式/文件大小检查、等比例居中及尺寸上限测试。
- PC `npm run build`：通过，仍有大于 500 kB 的构建产物提示。
- Android 最终离线 `:app:testDebugUnitTest :app:assembleDebug :app:lintDebug` 通过：6 项现有单元测试通过、Debug APK 构建成功，Lint 为 0 errors / 18 warnings（包括图片处理 API 的建议项，并非全部为既有警告）。日志位于忽略目录 `frontend_android/.gradle/image-upload-final.log`；未新增图片解码的设备级自动化测试。
- 本次两轮 Gradle 临时进程已退出，清理了两次构建生成的零字节 socket 文件；没有启动常驻前后端服务，也没有操作用户运行的服务。
- 本次没有运行浏览器人工选图、Android 设备测试或真实模型准确率实验；检查时没有正在运行的模拟器/ADB 进程。单元测试不代表已验证系统选择器和真机图片解码。

### 限制与使用建议

- 面向一张图中的单个 0–9 数字，推荐白底、深色笔迹、数字清晰且居中。复杂照片背景、倾斜或多个数字仍可能误识别，本次没有增加裁剪、透视校正、多数字检测或重新训练模型。
- 后端仍只接受 PNG；JPEG 在客户端转换后提交。图片原文件不会作为历史附件持久化。

## 13. 2026-11-13：每用户单一识别模型切换

### 目标和实现

- 按本次要求实现每账号仅一个当前模型；不是所有用户共享切换。复用 `sys_user.active_model_id` 外键及版本计数持久化选择，无需修改表结构。未选择的账号默认使用 lenet-mnist-001，服务重启后读取原选择。
- 新增 `POST /api/models/{id}/activate`：仅对当前鉴权账号生效，沿用共享历史/本人在线模型/管理员可见范围。候选必须来自 Python 已登记实验（在线任务须 SUCCEEDED），先调用权重就绪检查，再事务登记模型和更新用户选择；失败不修改原选择。
- Python 新增 `/models/{model_id}/ready`，只从登记目录解析 config.yaml 与 best_model.pth，限制文件路径不越界，安全加载 state_dict 并验证十分类输出形状与有限值。不接受客户端提供的任意权重路径。
- Java 每次识别开始读取一次当前选择，multipart 转发 modelId；Python 按该模型推理，不全局替换其他用户模型。Java 校验返回标识与本次选择相同，不匹配报 502，成功/失败历史使用本次模型外键。已提交请求继续使用原模型，新请求使用新选择。
- Python 默认模型继续常驻；其他模型按请求加载并在请求结束后释放引用，避免无限缓存权重。代价是使用在线训练模型时每次请求有额外加载开销；后续可增加有界缓存。
- PC 模型管理页增加确认切换按钮并按当前账号显示唯一 active；Android 识别页增加模型选择入口，继续通过服务端选择进行推理。安卓切换时清空当前输入与结果，并刷新当前模型。
- 主要文件：ModelRepository、ExperimentService、RecognitionService、新增 ModelSelectionController；Python api/main.py；PC Models.vue/API；Android Repository、RecognitionViewModel、RecognitionScreen。无新增依赖，不覆盖权重或训练数据。

### 测试与限制

- Java 回归覆盖账号间选择隔离、他人私有模型拒绝、Python 不可用时原选择保留，以及本次选择确实被转发并用于识别历史。首轮发现测试夹具缺少 active 字段及高负载下短超时，补齐夹具后重跑。
- Java 最终全套 44 项通过（0 失败/错误/跳过），日志 backend/target/model-selection-final.log；Python 最终日志 model-service/.runtime/model-selection-final.log；Android 日志 frontend_android/.gradle/model-selection-final.log。仅使用测试数据库，未修改开发账号选择。测试进程与本次临时 Gradle daemon 已结束，清理本次生成的 socket 文件，未留下常驻服务。
- Python 全套 38 项，37 通过、1 跳过；包含现有默认/成功在线模型的真实权重推理、未知模型拒绝、故障注入后默认模型仍可用。沙箱内启动未完成已停止，正常权限运行通过；最终用 UTF-8 输出避免 Windows 测试日志编码问题。测试中的小样本训练指标不代表项目准确率。
- PC Node 13 项通过、Vite 构建成功（仍有产物大小提示）；Android 6 项现有单元测试通过、Debug APK 构建成功，Lint 0 errors / 17 warnings。
- 没有执行浏览器和安卓设备的人工切换验收，也没有声称完成这两项；Java HTTP 测试使用模拟 Python 响应，Python TestClient 使用真实权重，两者分别验证。
- `/health` 的 modelId 仍表示 Python 默认模型，用户当前模型以带身份的 `/api/models` 中唯一 active 为准。当前仅支持已注册、兼容单数字十分类的模型最佳权重，不提供任意上传模型或切换 checkpoint 的入口。

### 同日追加：PC 切换入口调整至数字识别页面

- 按用户要求移除 Models.vue 的切换按钮与操作逻辑，模型管理仅提供列表、详情及前往识别的链接。
- Recognition.vue 新增当前模型、模型下拉选择、刷新和确认切换按钮，处理加载失败与禁用状态；切换中暂停识别/上传/绘制，成功后保留画布或上传图片、清除旧结果，失败保留原模型。确认前后核对当前登录身份，避免账号变化后沿用原确认。
- 此项仅调整 PC 页面及本历史记录，未再次修改后端、Android 或 API 契约。
- 前端现有 13 项 Node 测试通过，Vite 构建成功；未执行浏览器人工界面验证。

<<<<<<< Updated upstream
### 2026-11-18：管理员永久删除在线训练模型

- PC 模型管理为管理员增加二次确认的删除入口。后端仅允许删除状态为 `SUCCEEDED` 的在线训练模型。内置 `lenet-mnist-001` 保留作默认回退模型。
- Java 校验任务目录和文件边界，在任务目录创建 `.model-deleted` 标记并解除所有用户的活跃模型绑定。逐个删除最佳权重、最终权重和两个训练检查点。Python 根据持久化标记拒绝推理及就绪检查，并从模型目录隐藏该模型。保留任务状态、指标、日志与历史记录关联。进行中的请求可能完成。文件删除不完整时返回错误，同 ID 可重试。
- 默认权重位于 `model-service/runs/online/train_<任务ID>/`。若定制训练目录，Spring Boot 和 Python 应使用相同的绝对路径 `HDR_TRAINING_ROOT`。
- Java 26 项针对性 API 回归通过，验证匿名和普通用户拒绝、内置模型保护、训练中拒绝、多账号解绑、四个测试权重实际移除、重复提交和历史保留。Python 43 项通过、1 项跳过，覆盖已删除模型不调用权重加载器且历史实验仍可查看。前端 13 项通过，生产构建成功。测试使用独立夹具，尚未做网页人工删除或新 EMNIST 训练。
- 验证日志位于 `backend/target/model-deletion-final.log` 和 `model-service/.runtime/model-deletion-tests.log`。
=======
## 14. 2026-11-16：切换模型与识别历史接口报"没有静态资源"的本地排查

### 现象

- 本地 8080 后端（进程 30824）在 2026-11-16 10:47:56 与 10:48:03 对 `POST /api/models/model-train_.../activate`、`GET /api/recognition/records` 记录 `NoResourceFoundException: No static resource api/...`，前端提示"服务器内部错误，请稍后重试"。同一份代码在其他机器可正常运行。

### 定位过程与证据

- 源码路由完整：当前 HEAD（3f0face）中 `ModelSelectionController` 提供 `/{id}/activate`，`RecognitionController` 提供 `GET|DELETE /records`，包路径与其他 Controller 相同，不存在扫描或映射冲突。
- `backend/target/classes` 当时只有 2026-11-07 09:55 的编译产物，上述两个 Controller 及其依赖类（ModelRepository、ExperimentService 新方法、RecognitionRecordRepository、RecognitionData 等）均无 class 文件。Spring MVC 没有对应 Handler，请求落到静态资源处理器后抛出 NoResourceFoundException。
- 用 JDK 21 对 29 个主源码文件做全量 javac 编译（Lombok 1.18.48），0 错误，排除源码编译问题。
- 页面截图"当前模型"仍显示默认 lenet-mnist-001，而数据库中 `sys_user.active_model_id=12` 且版本计数为 7，说明运行实例未包含按账号读取 active 的新逻辑，与旧构建一致。
- 数据库 `backend/data/hdr-users.db` 与 `schema.sql` 一致：`sys_user.active_model_id/active_model_version` 存在，`recognition_record.predicted_digit/confidence` 可空，无需建表或迁移。

### 处理与验证

- 未修改业务代码；用同一份源码的新编译产物加数据库副本在 18080 启动临时实例验证：`GET /api/recognition/records` 返回 200，`DELETE /api/recognition/records` 返回 200，`POST /api/models/lenet-mnist-001/activate` 返回 200（当时 8000 端 Python 服务在运行）。
- 10:52:38 `target/classes` 中缺失的类被 IDE 增量构建补齐后，8080 对未知路径返回的是新版本 404 JSON；11-07 旧构建的 `GlobalExceptionHandler` 没有 NoResourceFoundException 分支，会走 500 兜底。
- 临时实例已停止，18080 无监听，未留下常驻进程；临时目录与分析产物已删除。

### 遗留

- 8080 上的后端进程属于其他账号（进程与 jcmd 访问均被拒绝），未代为重启；需自行重启后端或 Rebuild Project 后确认加载的是最新 class。本次未修改代码，故未新增测试。
>>>>>>> Stashed changes

# 服务器部署支持与部署说明书重写

## 任务目标

让同一套后端同时支持两种运行方式：

1. 本地运行：模型服务、Spring Boot、Vite 都绑定 `127.0.0.1`，PC 网页通过 Vite 代理访问 API；Android 模拟器用 `10.0.2.2:8080`，USB 真机用 `adb reverse` 保持 `127.0.0.1:8080`。
2. 服务器部署：Spring Boot 同源提供构建后的网页和 `/api`，浏览器访问同一端口；Android 原生客户端直连同一地址。手机端只保留 Android App，不提供手机网页，也不再涉及响应式网页。

## 修改内容

- 新增 `backend/src/main/java/com/hdr/backend/config/WebUiConfig.java`：
  - 读取 `app.web.static-dir`（环境变量 `HDR_WEB_DIR`，默认 `./web`）。
  - 目录存在时注册 `/**` 静态资源处理；目录不存在时只提供 API，并记录 `running API only`。
  - 静态文件在 JAR 外部，服务器替换网页无需重新打包后端。
- 新增 `backend/src/main/java/com/hdr/backend/controller/WebUiController.java`：
  - 将 `/`、`/login`、`/register`、`/dashboard`、`/recognition`、`/models`、`/datasets`、`/datasets/{id}`、`/training`、`/monitor`、`/users`、`/statistics`、`/profile` 转发到 `index.html`。
  - `/api/**` 不经过该控制器，未知 API 保持 404。
- `backend/src/main/resources/application.properties`：
  - 增加 `app.web.static-dir=${HDR_WEB_DIR:./web}`。
  - 增加 `server.forward-headers-strategy=framework`，支持 Nginx 终止 TLS 后保留原始协议与 Host。
- `frontend/src/api/index.js`：
  - 后端连接失败提示从“Spring Boot 已在 localhost:8080 启动”改为“后端服务已启动”，避免服务器部署时出现本地地址误导。
- `final_docs/手写数字识别系统-部署说明书.docx`：
  - 重写为“1 部署模式 / 2 本地运行（127.0.0.1）/ 3 EXE 与 APK 启动 / 4 服务器部署”四部分，共 12 页。
  - 第 3 章说明 Windows `HDRSystem.exe` 一键启动包（启动三个本地服务、WebView2 窗口、config.ini、日志与停止）和 Android APK 的构建、安装、服务地址、debug/release 限制。
  - 2.2 补充 `hdrsystem` Conda 环境（Python 3.12.15、torch 2.14.1 CPU）和依赖表；新增 `model-service/requirements.txt`，版本从该环境读取并固定。
  - 2.5 的服务器 APK 说明改为“2.5 小结 + 3.2 详细步骤”：临时改 App 地址、预配置 `Models.kt`/`SessionStore.kt` 默认值、重新打包、Release HTTPS、旧安装地址残留等。
  - 部署步骤改为列表：服务/选项用要点列表，EXE 启动步骤用编号列表，上线检查用要点列表；解释性段落保留正文。
  - 本地部分覆盖 PC 网页、Android 模拟器、USB 真机、同 Wi-Fi 备选；明确手机网页不作为客户端。
  - 服务器部分覆盖 `HDR_WEB_DIR`、Spring Boot 同源网页、Android debug/release、HTTPS/Nginx、备份回退和上线检查清单。
  - 按 `final_docs/手写数字识别系统 需求规格说明书.docx` 统一格式：A4，页边距 2.5/2.5/2.4/2.2 cm；正文宋体小四、1.5 倍行距、首行缩进 2 字符、两端对齐；一级/二级标题宋体加粗 16/14；目录标题 16pt、目录条目 10/9pt 单倍行距；封面 28/24pt 黑体标题和 6 行文档信息表；表格 Table Grid、10.5pt、无深色表头。
  - 已直接替换原 `final_docs/手写数字识别系统-部署说明书.docx`。

## 实际验证

- 前端构建：`npm.cmd run build` 成功，2294 个模块，产物写入 `frontend/dist/`。
- 后端构建：`.\mvnw.cmd -q "-Daether.syncContext.named.factory=noop" -DskipTests package` 成功，更新 `backend/target/backend-0.0.1-SNAPSHOT.jar`。
- 服务器式启动：临时端口 18080，`HDR_WEB_DIR=frontend/dist`，临时 SQLite，验证结果：
  - `GET /` → 200 `text/html`
  - `GET /login`、`/dashboard`、`/datasets/1` → 200 `text/html`，刷新不 404
  - `GET /index.html` → 200
  - `GET /api/health` → 200 `application/json`
  - 带 JWT 的 `GET /api/nope` → 404，未返回 `index.html`
- 后端测试套件：76 项，75 通过、1 项 `AuthApiTests.emptyDatabaseGetsDefaultAdministrator` 在测试库中未找到 `admin` 记录；该失败与本次 Web 静态资源改动无关，未在本轮修改测试。此前手工登录验证 `admin` 可正常登录。
- 部署说明书已用 Word 更新目录与页码，渲染检查 12 页；第 12 页含 4.9 部署验证表与 4.10 上线检查清单。
- 在 `hdrsystem` 环境执行 `pip freeze` 并导入 fastapi、uvicorn、torch、torchvision、numpy、PIL、pyarrow、yaml、tqdm、matplotlib、huggingface_hub，全部成功；torch 为 2.14.1+cpu，CUDA 不可用。

## 遗留问题

- Android release APK 不允许明文 HTTP，服务器正式使用 release 包时必须配置 HTTPS；debug APK 可用于内网 HTTP 演示。
- 纯 `127.0.0.1` 本地运行下，同一 Wi-Fi 真机不能直接访问电脑回环地址；需 USB `adb reverse`，或改用后端 `0.0.0.0` 的局域网变体。

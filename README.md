# hdr-model-system

**手写数字识别系统（HDR Console）** 是一个面向课程项目的端到端手写数字识别、模型管理与在线训练系统。PC 管理端与 Android 原生客户端共用 Spring Boot 后端；模型推理和训练由独立的 FastAPI/PyTorch 服务完成。

## 项目目标

- 支持单数字、数字串、实时数字串和散布数字识别，返回识别文本、置信度及十类概率。
- 提供模型管理、数据集管理、在线训练、训练监控、暂停/恢复/取消、训练中权重快照和基于已登记模型的微调。
- 提供识别历史、人工判定、统计分析与 CSV 导出；支持 USER/ADMIN 角色、注册登录、个人中心、用户管理和首次管理员初始化。
- Android 客户端提供与 PC 一致的识别模式、账号功能和服务地址配置，不内置模型或离线权重。

当前 PC 功能范围对应 48 条功能需求（FR）。

## 运行环境

| 组件 | 要求 |
| --- | --- |
| 操作系统 | Windows 11 64 位（本地演示）；服务端可使用 Windows 或 Linux |
| Java | JDK 21，Spring Boot 4.1.2，Maven Wrapper |
| Python | Python 3.12（验证环境 3.12.15），PyTorch 2.14.1 CPU、FastAPI、Uvicorn |
| Node.js | 22.18+ 或 24.12+，Vue 3、Vite 8、Element Plus、ECharts |
| 数据库 | SQLite 3，数据库文件 `backend/data/hdr-users.db` |
| 浏览器 | 近期 Chrome / Edge，桌面端建议 1440×900 及以上 |
| Android | Android 7.0（API 24）及以上，Kotlin + Jetpack Compose，compileSdk 37 |
| 训练硬件 | CPU，单任务训练，不依赖 GPU |

Android 构建使用工程内 Gradle Wrapper（Gradle 9.6）；详细要求见 [Android 客户端说明](frontend_android/README.md)。

## 快速开始

### 本地源码运行

建议为 Python 使用独立虚拟环境或 Conda 环境，并按 `model-service/requirements.txt` 安装依赖。

```powershell
# 终端 1：模型服务
cd model-service
python -m pip install -r requirements.txt
python -m uvicorn api.main:app --host 127.0.0.1 --port 8000

# 终端 2：Spring Boot 业务后端
cd backend
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--app.db.path=data/hdr-users.db"

# 终端 3：PC 前端
cd frontend
npm ci
npm run dev
```

访问 <http://127.0.0.1:5173>。健康检查地址：

- 模型服务：<http://127.0.0.1:8000/health>
- 业务后端：<http://127.0.0.1:8080/api/health>

首次启动空库会自动建表并创建初始管理员，默认账号 `admin`、密码 `admin123`（由 `INITIAL_ADMIN_USERNAME` / `INITIAL_ADMIN_PASSWORD` 配置），首次登录后应立即修改。未设置 `JWT_SECRET` 时，每次启动生成随机签名密钥，重启后需要重新登录。

## 部署

- **Windows 一键启动包**：位于 `release/HDRSystem-win64/`，双击 `HDRSystem.exe` 或 `start.bat`。需要本机 Java 21，以及已安装模型服务依赖的 Python 环境；不需要在运行机器上安装 Node.js。按 `config.ini` 配置 Python/Java 路径和端口，日志位于 `logs/`。启动器使用发布目录自带的网页静态服务和 `/api` 代理。
- **服务器部署**：先 `cd frontend && npm ci && npm run build`，再 `cd backend && ./mvnw -DskipTests package`。模型服务以单 worker、非 reload 方式启动并绑定 `127.0.0.1:8000`；Spring Boot 通过 `MODEL_SERVICE_URL` 访问它，并通过 `HDR_WEB_DIR` 指向 `frontend/dist` 同源提供网页与 `/api`。训练产物目录由 `HDR_TRAINING_ROOT` 指定。正式对外部署建议前置 Nginx 并启用 HTTPS。
- **Android 客户端**：用 Android Studio 打开 `frontend_android/`，或在 `frontend_android/` 目录执行 `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`。在 App 的“我的”中填写服务根地址（不带 `/api`）；模拟器默认使用 `http://10.0.2.2:8080`，真机使用电脑局域网地址或 `adb reverse tcp:8080 tcp:8080`。Debug 包允许本地 HTTP，Release 包需要 HTTPS 后端。

生产部署应设置独立的 `JWT_SECRET`、初始管理员密码和安全的数据目录；不要将 `backend/data/`、`model-service/runs/` 下的用户数据或权重产物提交到 Git。

## 概要设计

```text
PC 管理端（Vue 3） / Android 客户端（Kotlin + Compose）
                 │  REST / JSON，JWT
                 ▼
        Spring Boot 8080
        认证、用户、模型与训练编排、识别记录、统计
                 │
                 ├── SQLite：sys_user / model / recognition_record
                 │  HTTP（multipart / JSON）
                 ▼
        FastAPI 8000
        图像预处理、LeNet 推理、训练任务、检查点与快照
                 │
                 └── model-service/runs/：权重、训练指标、检查点和任务状态
```

- **`frontend/`**：PC 管理端，包含系统概览、数字识别、模型管理、数据集管理、模型训练、训练监控、统计分析和用户管理，以及个人中心。数字识别支持单数字、数字串、实时数字串和散布识别。
- **`backend/`**：Spring Boot REST 服务，负责 JWT 鉴权、USER/ADMIN 权限、用户与个人中心、模型和数据集管理、训练任务转发与轮询、识别记录、统计导出。业务数据使用 SQLite 的三张表：`sys_user`、`model`、`recognition_record`。
- **`model-service/`**：FastAPI + PyTorch 服务，负责图像预处理、LeNet/SmallCNN 推理、训练选项、在线训练、暂停/恢复/取消、检查点和权重快照。内置 MNIST、EMNIST MNIST，支持自定义数据集；模型和实验数据读取 `model-service/runs/`。
- **`frontend_android/`**：Kotlin + Jetpack Compose 原生客户端，支持单数字、数字串、实时识别、散布识别、账号与服务地址配置；Token 使用 Android Keystore 加密保存。
- **`release/HDRSystem-win64/`**：Windows 一键启动包，内含后端 JAR、前端构建产物和模型服务目录。

客户端只调用 Spring Boot，不直接访问 FastAPI；模型服务默认只监听本机回环地址。密码使用 BCrypt 摘要存储，登录签发 24 小时 JWT；USER/ADMIN 角色由后端校验，修改密码会使此前签发的 Token 失效。

训练为 CPU 单工作线程、一次一个任务，忙时返回 409；训练期间可在监控页查看曲线和日志，暂停、取消或保存检查点。在线训练产物写入 `model-service/runs/online/train_<UUID>/`，完成后登记为模型，但不自动替换当前识别权重。模型在 MNIST 测试集上的历史最佳准确率为 99.13%，该指标不代表网页或手机自然手写的实际准确率；置信度仅为模型输出，不保证判定正确。

## 目录结构

```text
backend/                 Spring Boot 业务后端
frontend/                Vue 3 PC 管理端
model-service/           FastAPI + PyTorch 模型服务
frontend_android/        Android 原生客户端
release/HDRSystem-win64/ Windows 一键启动包
docs/ai-history/         开发与验证记录
```

## 测试与验证

```powershell
# model-service
cd model-service
python -m unittest discover -s tests -v
python scripts/verify_model.py

# backend
cd ..\backend
.\mvnw.cmd test

# frontend
cd ..\frontend
npm run build

# Android
cd ..\frontend_android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

更完整的自动化结果、人工验证和限制说明见 [AI 开发历史](docs/ai-history/README.md)；模型服务接口和实验文件约定见 [模型服务说明](model-service/README.md)，手机端构建与连接说明见 [Android 客户端说明](frontend_android/README.md)，Windows 发布包使用说明见 [发布包 README](release/HDRSystem-win64/README.txt)。

课程交付文档（需求规格、详细设计、测试计划/报告、安装手册、用户手册、项目计划与总结）另行归档；本 README 保留工程入口和运行摘要。

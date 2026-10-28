# 第一阶段：PC 管理后台基础框架与本地联调

- 任务日期：2026-10-28（Asia/Shanghai）。
- 本记录由当前源码、第一阶段工具执行记录、原工作区 README 和本地测试报告整理，不复制完整对话。
- 本轮仅整理文档并恢复根 README，没有重跑构建、测试或修改业务代码。下述运行结果属于第一阶段当时的验证，不代表之后所有环境均已验证。

## 1. 任务目标与范围

完成第一周 PC 管理后台基础框架，建立 Vue → Axios → Vite Proxy → Spring Boot Controller → Service → JSON → Vue 的真实本地请求链路。前后端独立运行，不将前端打包进 Spring Boot。

不重新初始化项目，不修改 Git 配置和忽略规则，不提交 Git；不接数据库、Python、Spring Security、Docker、Redis、消息队列或云服务。保持既有识别代码不变；当时扫描到的 frontend/src 和 backend/src 是初始模板，未发现单数字识别业务实现。

## 2. 技术栈、主要文件与依赖

- 前端：Vue 3 + Vite，新入口和业务代码使用 JavaScript；保留原有 TypeScript 模板工具和配置。构建使用 vite build，不再把模板类型检查作为构建前置条件。
- 后端：Java 21、Spring Boot 4.1.2、Maven Wrapper，Group 为 com.hdr，基础包为 com.hdr.backend，保留 application.properties。
- 新增 npm 依赖（package.json 声明）：Axios ^1.21.0、ECharts ^6.1.0、Element Plus ^2.14.7、Pinia ^4.1.0、Vue Router ^5.4.0；package-lock.json 同步更新，精确安装版本以锁文件为准。
- 未新增 Maven 依赖；沿用 webmvc、webmvc-test、devtools、Lombok 等已有依赖。
- 环境：Windows、JDK 21（配置 JAVA_HOME）、Node.js 满足 ^22.18.0 或 >=24.12.0。首次安装需要访问 npm/Maven 仓库。

主要文件和目录：

| 位置 | 改动用途 |
| --- | --- |
| frontend/index.html、src/main.js、src/App.vue | 中文页面入口与应用初始化 |
| frontend/src/router/index.js | 七个页面、默认路由、未知路径重定向 |
| frontend/src/layouts/AdminLayout.vue | 菜单、顶栏、面包屑、演示提示 |
| frontend/src/views/ | 七个独立业务页面 |
| frontend/src/api/index.js | Axios、统一 API 路径、错误转换 |
| frontend/src/stores/system.js | Pinia 共享后端健康状态 |
| frontend/src/composables/useRemote.js | 加载、错误、重试及请求顺序控制 |
| frontend/src/components/RemoteState.vue、DataChart.vue | 公共状态、ECharts 生命周期和自适应尺寸 |
| frontend/src/assets/main.css | 浅色布局与响应式样式 |
| frontend/vite.config.ts | 保留既有配置文件，增加 5173 端口与 /api 代理 |
| backend/src/main/java/com/hdr/backend/controller/ManagementController.java | 只读接口与参数检查 |
| backend/src/main/java/com/hdr/backend/service/DemoDataService.java | 唯一业务演示数据来源 |
| backend/src/main/java/com/hdr/backend/dto/DemoData.java | 模型、任务、用户、统计 DTO |
| backend/src/main/java/com/hdr/backend/common/ | ApiResponse 与 GlobalExceptionHandler |
| backend/src/test/java/com/hdr/backend/ApiIntegrationTests.java | 真实 HTTP 集成测试 |

## 3. 前端七个页面

| 路由 / 文件 | 实现情况与边界 |
| --- | --- |
| /dashboard / Overview.vue | 模型总数、活跃模型、训练任务、识别次数；近期任务和七日趋势，均来自后端演示 API |
| /training / Training.vue | 数据集、模型、Epoch、Batch Size、Learning Rate 表单；Epoch 1–100、Batch Size 1–1024 的整数校验，Learning Rate 0.000001–1；只校验，不创建或启动训练 |
| /monitor / Monitor.vue | 任务列表、详情请求、静态进度、参数、Loss/Accuracy 曲线、演示日志；没有真实运行或实时轮询 |
| /models / Models.vue | 名称、版本、训练时间、准确率、演示活跃状态与详情；切换仅提示未接入，不改变模型 |
| /recognition / Recognition.vue | 320×320 Canvas，鼠标/触控笔绘制和清空；识别入口明确提示未接入，数字、置信度、概率保持空状态 |
| /users / Users.vue | 用户列表、用户名后端搜索、角色与状态；不执行登录、权限控制或账号修改 |
| /statistics / Statistics.vue | 识别趋势、数字类别分布、模型使用统计，明确标注演示数据 |

公共能力包括左侧菜单、顶栏、标题与面包屑、响应式布局、加载状态、空数据、错误提示和重试。页面不写死后端服务器地址；Axios 的 baseURL 为 /api，Vite 将其代理到 http://localhost:8080。开发模式支持深层路由刷新。

## 4. 后端结构与 API

Controller 处理请求，Service 提供演示数据，DTO 定义数据结构，common 提供统一返回与异常处理。无数据库或外部模型调用，因此未增加无实际用途的配置层。

统一响应字段为 code、message、demo、data。健康接口 demo=false，其余业务查询 demo=true。用户搜索超过 50 字符、非法或非数字任务 ID 返回 HTTP 400；不存在的任务返回 HTTP 404。全局异常处理也提供通用 HTTP 500 响应。

| 方法 | API | 用途 |
| --- | --- | --- |
| GET | /api/health | 真实健康状态 UP、阶段 week-1 |
| GET | /api/dashboard/summary | 概览及近期任务 |
| GET | /api/models | 模型列表 |
| GET | /api/training/tasks | 任务列表 |
| GET | /api/training/tasks/{id} | 正整数 ID 对应的任务详情 |
| GET | /api/users?search=admin | 用户名搜索，忽略大小写并去除首尾空格 |
| GET | /api/statistics/summary | 三类统计图数据 |

未添加训练启动、模型激活或预测写接口，不返回虚假的业务成功结果。

## 5. 演示数据与后续替换

所有业务名称、版本、日期、准确率、次数、用户、任务和训练日志均为人工编写的演示数据，不是实际训练或识别结果。例如当前的 3 个模型、2 个任务、1,568 次识别和 98.6% 准确率只是展示值。唯一来源是 backend/src/main/java/com/hdr/backend/service/DemoDataService.java，前端不维护另一套演示数据。

- 修改模型：models()；任务、曲线及日志：tasks()；用户：users()；图表：statistics()。
- dashboard() 根据列表汇总模型数、活跃模型数和任务数，但识别次数目前是固定值；修改时应同步维护趋势、类别分布及模型使用次数的总和。
- 修改演示数据后重启后端并刷新页面。
- MySQL 接入时，以 Repository 查询替代固定列表，尽量保持 DTO 与 API 契约。
- Python 接入时，增加独立推理/训练服务客户端；仅在获得真实结果后显示预测或真实任务状态。
- 接入真实数据后相应调整 demo 标记和前端演示提示；字段变化同步更新前端和接口测试。

health 检查的是实际服务可用性，Canvas 笔画是用户真实输入；它们不代表模型已经接入。

## 6. 实际构建、测试与本地联调

### 自动化与命令证据

| 检查 | 第一阶段实际结果 | 证据与限制 |
| --- | --- | --- |
| npm install vue-router pinia element-plus echarts axios | 安装成功，新增 80 个包（包含传递依赖） | 当时命令输出及当前清单、锁文件 |
| npm run build | 修正 Monitor.vue 日志换行表达式后成功，最后一次构建也通过 | 当时 Vite 命令输出；部分 Element Plus/ECharts 产物超过 500 kB，存在包体积提示 |
| Maven 编译与测试 | 3 项通过、0 失败、0 错误、0 跳过 | 当前可读取 backend/target/verification.log 和 surefire-reports；完成时间 2026-10-28 11:27:42 +08:00 |
| 原有 BackendApplicationTests | 1 项上下文测试通过 | backend/target/surefire-reports/com.hdr.backend.BackendApplicationTests.txt |
| ApiIntegrationTests | 2 项真实 HTTP 测试通过 | backend/target/surefire-reports/com.hdr.backend.ApiIntegrationTests.txt |
| Vite Proxy 请求 | 七个查询路径均返回 code=200；health demo=false，业务查询 demo=true | 当时 PowerShell 对 5173/api 的实际 HTTP 请求输出 |

HTTP 集成测试通过随机端口启动真实 Spring Boot：一个测试遍历七个查询路径，断言 HTTP 200 及响应包含 code=200 和 data 字段；另一个断言任务 ID 0、999、abc 分别返回 400、404、400。测试没有全面断言响应数据语义，也没有覆盖全部异常分支，不应将其描述为完整契约验证。

本地报告属于构建产物，可能在清理 target 后消失，不纳入历史文件的长期依赖；此处保留已核实的结果摘要。本次文档整理未重新运行它们。

### 浏览器人工冒烟验证（来自此前工具记录）

实际启动前端 5173 和后端 8080 后，已逐一访问七个页面，确认：

- 概览统计和趋势图能够加载后端数据，完整代理请求链路正常。
- 点击训练参数校验，提示通过且训练未启动。
- 点击查看监控，加载任务参数、Loss/Accuracy 曲线与日志。
- 模型列表与用户列表展示正常，搜索 admin 返回单行。
- Canvas 实际拖动产生笔画，点击清空后画布恢复空白。
- 统计页图表绘制正常，刷新 /statistics 可恢复页面。
- 后端未启动时显示连接失败和重试入口；启动后能够重新加载，健康状态可刷新。
- 已检查的浏览器日志没有 error/warn；这不代表覆盖所有交互或完整浏览器自动化回归。

此前曾因本地服务不可访问导致浏览器超时，重启开发服务后完成上述验证。没有把最初的失败尝试当作通过，也没有实际运行真实训练或推理。阶段结束时关闭了本次启动的服务。

## 7. Java 临时目录问题与处理

最初 Maven Wrapper 尝试写用户目录失败，随后将 Maven 缓存限制在项目内；下载还遇到连接失败，之后下载成功。HTTP 测试启动 Tomcat 时出现 Unable to establish loopback connection / Invalid argument: connect。仅尝试 IPv4 参数未解决；将 JVM 的 Unix Domain Socket 临时路径设为当前项目目录后，3 项测试通过并成功启动 8080 服务。

此前受限环境的 TEMP 路径较长，临时路径与回环套接字建立有关；未进一步独立证明路径长度是唯一根因，不应把这一推测当作所有 Windows 环境的确定结论。

验证时 Maven 在 backend 目录执行，并使用以下 JVM 参数：

~~~powershell
.\mvnw.cmd -B -ntp '-DargLine=-Djdk.net.unixdomain.tmpdir=.' test
.\mvnw.cmd -B -ntp '-Dspring-boot.run.jvmArguments=-Djdk.net.unixdomain.tmpdir=.' spring-boot:run
~~~

实际执行时还设置了项目内 MAVEN_USER_HOME 和 maven.repo.local；阶段结束后缓存移至 backend/target/local-maven，npm 临时缓存移至 frontend/node_modules/.cache/hdr-npm。它们都是本地构建产物，不修改 .gitignore，不作为历史附件提交。

## 8. Windows 本地使用与验收参考（迁移自原工作区 README）

建议先启动后端，再启动前端，两个项目独立运行，不需要 Python 或数据库。

1. IntelliJ IDEA 打开 backend，导入 pom.xml，Project SDK 和 Maven Runner JRE 选择 Java 21；等待同步后运行 com.hdr.backend.BackendApplication。
2. 打开 http://localhost:8080/api/health，确认 code=200、data.status=UP。
3. WebStorm 打开 frontend，在终端执行 npm install（锁文件可用时也可 npm ci），然后 npm run dev。
4. 打开 http://localhost:5173，F12 的 Network 中查看 /api 请求。
5. 普通环境先按默认方式运行。若 IDEA 也出现相同回环问题，在 Run Configuration 的 VM options 加 -Djdk.net.unixdomain.tmpdir=.，Working directory 设为 backend。

命令方式：在 backend 终端执行 .\mvnw.cmd spring-boot:run；frontend 终端执行 npm install、npm run dev。构建验证分别使用 npm run build 和 .\mvnw.cmd test。停止使用 Ctrl+C 或 IDE Stop；5173 已占用时应先停止旧服务。

可追加的手动验收步骤（不是本记录声称全部已经执行的自动化测试）：

1. 逐项点击七个菜单，检查标题、面包屑与内容，并刷新 /statistics。
2. 训练页清空 Epoch 后校验，再恢复有效参数，确认不会产生新训练任务。
3. 模型页查看详情和点击切换，确认切换提示未接入且活跃状态不变。
4. 识别页绘制、清空并点击识别，确认结果保持空白和显示未接入提示。
5. 用户页搜索不存在的名称，检查空状态。
6. 停止后端后刷新概览，确认错误提示；重启后点重新加载恢复。

## 9. 未完成功能和后续方向

未接入真实模型训练、实时训练进度、推理、模型加载/发布/激活、MySQL 持久化、真实账号管理、登录或权限控制。前端当前参数及画布仅保存在内存；刷新会重置。当前配置面向本地开发，不提供生产部署方案。包体积仍有优化空间。

下一阶段优先：确定 Canvas 图像尺寸、黑白反转、归一化等预处理规则和 Python 推理 DTO，打通真实单数字识别闭环；随后引入 MySQL、训练任务持久化和真实监控，再逐步实现模型及用户管理。

## 10. 本次文档迁移和 README 恢复依据

根 README 的明确原始版本来自 Git 提交 1cb870c0c88573c2f3490b2aa2ca94acf1770b39（Initial commit）。原始内容为项目名称 hdr-model-system 及英文项目简介；按 Git blob 原字节恢复，没有回退其他文件。第一阶段扩写 README 中的功能、启动、验证、演示数据和后续接入说明已迁移至本记录。原始 README 不再承担 AI 工作日志用途。

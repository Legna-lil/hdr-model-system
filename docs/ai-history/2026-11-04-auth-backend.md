# 注册 / 登录后端接口（SQLite + JWT）

- 任务日期：2026-11-04（Asia/Shanghai）。
- 技术栈：Java 21、Spring Boot 4.1.2、Spring JDBC、spring-security-crypto（BCrypt）、com.auth0:java-jwt 4.5.0。

## 1. 任务目标与范围

按 `docs/database-and-api-design.md` 与既定计划实现 `POST /api/auth/register`、`POST /api/auth/login`：注册写入 `sys_user`（BCrypt 存密码），登录校验并签发 HS256 JWT。本轮只签发、不做接口鉴权拦截；不实现识别记录、用户启停、活跃模型切换、模型登记。

## 2. 修改内容

| 文件 | 改动 |
| --- | --- |
| backend/pom.xml | 新增 `spring-security-crypto`（版本由 Boot BOM 管理）与 `com.auth0:java-jwt:4.5.0` |
| backend/src/main/resources/application.properties | 新增 `app.jwt.secret`（支持 `${JWT_SECRET:...}` 覆盖）与 `app.jwt.expiration-hours=24` |
| backend/src/main/java/com/hdr/backend/config/DatabaseConfig.java | 数据库路径改为可配置 `app.db.path`（默认 `data/hdr-users.db`） |
| backend/src/main/java/com/hdr/backend/repository/UserRepository.java | 新增 `findByUsernameForAuth` 与 `insert`（生成主键、返回新用户） |
| backend/src/main/java/com/hdr/backend/dto/AuthData.java | 新增注册/登录请求与响应 DTO |
| backend/src/main/java/com/hdr/backend/service/AuthService.java | 新增：注册校验与 BCrypt 摘要、登录校验与 JWT 签发 |
| backend/src/main/java/com/hdr/backend/controller/AuthController.java | 新增两个 POST 接口，统一 ApiResponse 包装（demo=false） |
| backend/src/test/java/com/hdr/backend/AuthApiTests.java | 新增 5 项接口测试，使用 `app.db.path=target/auth-test-users.db` 独立临时库 |
| frontend/src/views/Login.vue、Register.vue | 删除“接口尚未实现”提示（其余逻辑不变） |
| docs/database-and-api-design.md | register/login 移入已实现清单，补充校验规则，规划一节同步收缩 |
| README.md | 补充注册/登录已提供、鉴权拦截未接入的说明 |

## 3. 实际测试及结果

| 检查 | 结果 |
| --- | --- |
| 后端 `mvn clean test` | 通过，18 项测试 0 失败 0 错误（新增 AuthApiTests 5 项覆盖注册、哈希、参数校验、重复用户名 409、登录签发与 401/403） |
| 前端 `npm run build` | 成功 |
| 联调验证 | 未启动前端与后端做浏览器人工冒烟，接口行为以自动化测试为准 |

过程中发现 SQLite 唯一约束异常未被 Spring 翻译为 `DataIntegrityViolationException`，重复用户名首次返回 500；已在 `AuthService` 增加注册前查重并对底层异常按 “UNIQUE” 关键字兜底映射为 409，修复后全部测试通过。

## 4. 遗留问题

1. JWT 只签发不校验：无鉴权过滤器，`Authorization: Bearer` 尚不被任何接口读取；前端 `localStorage.hdr_token` 已存但未使用。
2. 登录态管理（前端路由守卫、顶栏显示当前用户、退出登录）未实现。
3. 用户启停、活跃模型切换、模型登记、识别记录落库与分页、审计日志仍属规划范围。
4. 开发默认 JWT secret 写在配置中，生产/提交环境应通过 `JWT_SECRET` 覆盖。

## 5. 2026-11-05 追加：注册边界修复与接口鉴权

本节延续既有注册登录工作，保留上文作为 11 月 4 日的历史状态。上文「只签发、不校验」「顶栏/退出未实现」等限制已由本节及 auth-pages 同日追加内容更新。

### 目标与改动

1. 修复纯空白密码能注册却不能登录的问题：注册拒绝纯空白、限制 6–64 位及 UTF-8 72 字节（BCrypt 边界），保留正常密码的首尾空格。前端同步相同规则。
2. GlobalExceptionHandler 明确将请求体缺失/JSON 损坏返回 400，415 使用通用媒体类型提示，认证接口不再提示上传图片。
3. 新增 config/AuthConfig.java，使用已有 Spring MVC 拦截器，不增加认证依赖。/api/** 除健康检查、注册、登录外均校验 Bearer JWT；验证签名、issuer、exp、uid、subject，并读取当前数据库确认账号有效。
4. 新增 GET /api/auth/me，返回 id/username/nickname/role，不返回密码摘要。新增 UserRepository.findByIdForAuth，AuthService.authenticate。用户列表只允许当前数据库角色 ADMIN，普通用户 403，未登录/失效 token 401，角色不信任 JWT 中旧的 role。
5. 移除公开固定开发签名密钥。JWT_SECRET 未配置时每次启动生成随机密钥，重启需重新登录；可配置私有密钥保持跨重启有效，不写入文档或 Git。有效期仍为 24 小时。
6. 原识别和实验接口测试通过真实注册/登录取得凭证后回归，没有为测试关闭鉴权。所有 Spring 测试上下文显式使用 backend/target 下的独立 SQLite，避免测试写入正常 backend/data 用户库。
7. 原 Python HTTP 联调脚本 verify_http.py、verify_experiment_http.py 增加 HDR_API_TOKEN 环境变量支持，只调整 HTTP 凭证，不改变推理、数据或权重。相应操作更新至数据集指南。

主要修改：AuthService、AuthController、UserRepository、GlobalExceptionHandler、application.properties；新增 AuthConfig、测试辅助 AuthenticatedApiTest，扩展 AuthApiTests，并调整其余 Java 集成测试的凭证及数据库隔离。前端变更见 auth-pages 同日记录。README、数据库/API 文档、项目概览、指南及历史索引同步。无新增 npm/Maven/Python 依赖，不改数据库结构、.gitignore、Conda 或模型代码，不执行 Git 提交。

### 实际验证与问题

- 先新增回归测试：复现空白密码注册返回 200、未登录读用户接口返回 200、/auth/me 尚无有效处理等问题，再实现修复。初次离线 Maven 因项目缓存缺同学已引入的 JDBC/JWT 等依赖失败，在线尝试无进展后中止；从本机已有 .m2 只读复制缺少的 JAR/POM 到 backend/target 缓存后成功，未更改用户全局依赖缓存或项目依赖声明。
- Maven 完整编译与测试：22 项通过，0 failures/errors。认证 9 项覆盖注册/BCrypt/重复账号/签发、纯空白、正常密码空格保留、多字节上限、JSON 缺失/损坏、健康匿名可用、其他接口缺凭证 401、普通账号读用户 403、当前数据库角色变更、生效状态、已删除账号、过期/伪造/无 exp token、带路径参数的用户接口权限。原预测和真实元信息转发测试通过（上游为测试 HTTP 服务）。
- 前端 6 项 Node 测试通过，构建成功；仍有既有大包提示。浏览器已实际验证注册、短密码拦截、登录、刷新恢复身份、普通账号管理页阻断和退出。
- 本轮隔离后端访问 Python 上游失败，概览真实数据区域显示 503。未停止或重启用户的 Python 来排查，未将本轮浏览器真实推理记为通过；Python 模型/权重没有修改。两个 Python HTTP 脚本仅校验语法，本轮没有重跑真实三服务脚本。

实际命令（对应目录）：

```powershell
# backend，已有缓存、所有测试独立库
$env:MAVEN_USER_HOME="$PWD\target\local-maven"
.\mvnw.cmd -o -B -ntp '-Dmaven.repo.local=target/local-maven/repository' '-DargLine=-Djdk.net.unixdomain.tmpdir=.' test
# frontend
node --test tests/*.test.js
npm run build
```

证据为可清理产物 backend/target/auth-fix-red.log、auth-fix-tests.log、auth-path-red.log、auth-full-tests.log、surefire-reports；frontend/node_modules/.cache/auth-fix-build.log。文件名 auth-path-red.log 对应补充路径用例实际已通过，不代表该用例曾失败。

### 服务隔离与清理

开始发现用户已有 8000/8080/5173 服务（PID 71228/63680/64572），未对它们发送停止、重启或结束指令。为测试另起 Java 18080（会话11462、包装33120、监听67688）和 Vite 15173（会话73465、包装72324），通过运行时配置将测试代理指向 18080，不修改正式 Vite 配置；数据库为 target/ui-auth-test-users.db。

本次两个包装进程及子进程共 6 个身份已记录 PID、创建时间、命令，保存在 target/auth-fix-processes.json。测试结束通过原会话 Ctrl+C 关闭，对照身份确认 remainingOwned=[]。最终复核 18080/15173 无监听，8000/8080/5173 也已无监听，原用户 PID 不再存在；没有对这些用户 PID 执行任何清理操作，其退出原因本轮未确定，不能推断为一直运行。结果见 target/auth-fix-cleanup.json。

### 当前边界

注册固定 USER，不自动创建或提升管理员；维护者需要在自己的数据库中确认并设置管理员，操作说明见根 README。前端退出只清除本机状态，不实现服务端 token 撤销列表、刷新 token、找回密码、限流或账号管理写接口。在线训练、模型切换和识别统计落库仍未实现。

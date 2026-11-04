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

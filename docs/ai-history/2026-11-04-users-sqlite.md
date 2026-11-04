# 用户管理接入本地 SQLite 数据库

- 任务日期：2026-11-04（Asia/Shanghai）。
- 技术栈：Java 21、Spring Boot 4.1.2、Spring JDBC（JdbcTemplate）、org.xerial:sqlite-jdbc。

## 1. 任务目标与范围

将后端 `/api/users` 用户列表从写死的演示数据改为读取本地 SQLite 数据库，使用 IntelliJ IDEA 自带的 SQLite 驱动能力（数据库文件可用 IDEA 的 Database 工具窗口直接打开）。仅覆盖现有功能：用户列表与用户名搜索，不新增登录、权限或账号增删改。

## 2. 修改内容

| 文件 | 改动 |
| --- | --- |
| backend/pom.xml | 新增 `spring-boot-starter-jdbc` 与 `org.xerial:sqlite-jdbc`（版本由 Spring Boot 4.1.2 BOM 管理，为 3.53.4.0） |
| backend/src/main/resources/application.properties | 移除演示期无数据库说明；数据源改为在 `DatabaseConfig` 中代码配置 |
| backend/src/main/java/com/hdr/backend/config/DatabaseConfig.java | 新增：创建 `data` 目录并暴露 `org.sqlite.SQLiteDataSource`，数据库文件为 `backend/data/hdr-users.db` |
| backend/src/main/java/com/hdr/backend/repository/UserRepository.java | 新增：启动时建表并按空表幂等写入 3 个初始账号，`findAll(search)` 按用户名忽略大小写模糊查询 |
| backend/src/main/java/com/hdr/backend/dto/User.java | 新增 `User` record |
| backend/src/main/java/com/hdr/backend/dto/DemoData.java | 移除 `User` record（改由独立 DTO 承担） |
| backend/src/main/java/com/hdr/backend/service/DemoDataService.java | 移除 `users()` 演示方法 |
| backend/src/main/java/com/hdr/backend/controller/ManagementController.java | 注入 `UserRepository`，`/api/users` 改为查询数据库并返回 `demo=false`（message=真实用户数据） |
| frontend/src/views/Users.vue | 用户列表标签由“演示账号”改为“SQLite 持久化” |
| frontend/src/layouts/AdminLayout.vue | 顶部提示改为“用户来自本地 SQLite；识别统计仍为演示数据” |
| README.md | 本地开发说明补充用户来自 SQLite，并说明数据库文件位置 |
| .gitignore | 忽略 `backend/data/` |

初始数据沿用原演示账号：admin/管理员、researcher/研究员、student/普通用户，仅作为首次启动的占位数据，不视为真实业务数据。

## 3. 实际测试及结果

以下均为本次实际执行并核实的结果：

| 检查 | 结果 | 说明 |
| --- | --- | --- |
| 后端 `mvn clean test` | 通过，12 项测试 0 失败 0 错误 | 使用 IntelliJ 自带 Maven 3.9.16，需在沙箱外运行（见遗留问题 3） |
| 前端 `npm run build` | 成功 | Vite 8.3.5，仅保留既有的大包体积提示 |
| SQLite 文件 | 生成 `backend/data/hdr-users.db`（12,288 字节） | 首次启动自动建表 |
| 用户表数据 | 3 条，中文角色/状态存储正确 | 用 Python sqlite3 只读查询确认 |

`mvn clean test` 覆盖 Spring Boot 上下文启动、SQLite 数据源初始化、`UserRepository` 建表与种子数据写入，以及 `/api/users` 返回 HTTP 200 且包含 `code=200` 与 `data` 字段。未人工启动前端做浏览器冒烟验证。

## 4. 遗留问题

1. 只实现读取（列表 + 搜索），未实现用户新增、修改、删除与登录权限；后续需要时再扩展 Repository 与接口，并同步前端。
2. 种子数据为原演示账号，接入真实账号来源后需同步调整 `demo` 标记、前端提示与接口测试。
3. 当前 Windows 沙箱不允许 javac 对 `~/.m2` 下 jar 做真实路径解析，Maven 需在沙箱外运行；本次使用 IntelliJ 自带 Maven 并设置 `MAVEN_OPTS=-Duser.home=C:\Users\m1590` 以修正本地仓库路径。
4. 数据源使用 SQLite 自带 `SQLiteDataSource`（无连接池），适合当前低并发只读场景；若后续写操作增多，需评估锁与并发策略。

## 5. 同日追加：按数据库与接口设计文档重构表结构

### 任务目标与范围

团队新增了 `docs/database-and-api-design.md` 作为数据库设计基准，要求只保留 `sys_user`、`model`、`recognition_record` 三张表。本次按该文档把上一版单表 `users` 结构调整为三表设计，并让 `/api/users` 继续可用。范围限定为数据库结构本身，未实现文档中的注册、登录、模型登记、识别记录写入等接口。

### 关键决策：存储引擎

文档指定 MySQL 8.0 + InnoDB + utf8mb4，本机未安装 MySQL，且用户此前明确要求使用 IntelliJ 自带的 SQLite。经权衡后保持 SQLite，DDL 做等价适配：`BIGINT UNSIGNED`/`TINYINT` → `INTEGER`、`DECIMAL` → `NUMERIC`、`JSON` → `TEXT`、`AUTO_INCREMENT` → `AUTOINCREMENT`；`updated_at` 的 `ON UPDATE` 行为 SQLite 不支持，待写接口落地时在应用层维护。若后续要切换到 MySQL，本文文档中的建表语句可直接执行，代码侧只需替换数据源与方言相关细节。

### 修改内容

| 文件 | 改动 |
| --- | --- |
| backend/src/main/resources/schema.sql | 新增：按文档建立三张表（含 UNIQUE、外键、软删除列、复合索引），清理旧 `users` 表 |
| backend/src/main/resources/application.properties | 新增 `spring.sql.init.mode=always` |
| backend/src/main/java/com/hdr/backend/config/DatabaseConfig.java | 开启 SQLite 外键强制（`PRAGMA foreign_keys`） |
| backend/src/main/java/com/hdr/backend/repository/UserRepository.java | 移除建表与种子逻辑，改为只查 `sys_user`（过滤 `deleted=0`） |
| backend/src/main/java/com/hdr/backend/dto/User.java | 字段改为 id、username、nickname、role、status、createdAt |
| backend/src/test/java/com/hdr/backend/DatabaseSchemaTests.java | 新增：断言三张表存在 |
| frontend/src/views/Users.vue | 列表适配 nickname/role(USER,ADMIN)/status(1,0) 显示 |
| README.md | 更新数据库初始化说明 |

### 实际测试及结果

| 检查 | 结果 |
| --- | --- |
| 后端 `mvn clean test` | 通过，13 项测试 0 失败 0 错误（含新增三表存在性测试与 `/api/users` 集成测试） |
| 前端 `npm run build` | 成功 |
| SQLite 实际文件 | 仅存在 `sys_user`、`model`、`recognition_record` 三张业务表及内部 `sqlite_sequence`，列名与文档一致，`idx_user_time`、`idx_model_time` 两个索引存在，旧 `users` 表已删除 |

### 遗留问题

1. `sys_user.password_hash` 要求 BCrypt，而注册/登录接口尚未实现，因此未预置任何账号，`sys_user` 当前为空；实现注册接口后由注册写入，或另行预置管理员。
2. 文档中的其余接口（注册、登录、JWT、启停用户、切换活跃模型、识别记录写入与分页、模型登记等）尚未实现。
3. 外键强制已在连接层开启，但应用层取值校验（role、status、client_type、概率和等）尚未落地。

## 6. 同日追加：数据库与接口设计文档与实现对齐

### 任务目标

应要求修改 `docs/database-and-api-design.md`，使其内容与仓库当前实现保持一致：存储引擎由 MySQL 8.0 描述改为本地 SQLite；表 DDL 替换为 `schema.sql` 中的实际 SQLite 语句；接口清单改为已实现的接口，未实现的接口与取值规则单独标注为规划；并补充数据库文件位置、初始化方式与外键开启等实现细节。

### 修改内容

- `docs/database-and-api-design.md` 整体重写：修订说明、存储与初始化、SQLite 设计原则、三张表 DDL 与字段说明、文件承载数据、已实现接口清单（含 demo 标记）、已实现校验规则、尚未实现（规划）、后续约定。
- `docs/ai-history/2026-11-04-users-sqlite.md` 追加本节记录。

### 实际核对

核对过 `ManagementController`、`RecognitionController`、`ExperimentService`、`GlobalExceptionHandler`、`schema.sql`、`DatabaseConfig`、`model-service/api/main.py` 与 `experiments.py` 后成文；文档中的接口、状态码与 DDL 均与上述源码一致。本次仅改文档，未改代码，也未重跑测试。

### 遗留问题

文档第 8 节「尚未实现（规划）」与需求规格中部分既有设计（注册/登录、模型登记、识别记录落库、审计日志）尚未在代码中落地，属于后续开发范围。

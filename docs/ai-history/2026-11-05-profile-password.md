# 个人中心与修改密码

日期：2026-11-05（Asia/Shanghai）。

## 目标与范围

新增个人中心，至少支持当前用户修改密码。实现账号信息展示、原密码验证、新密码/确认密码校验，成功后要求重新登录并拒绝该账号所有旧 token。沿用 Vue/Element Plus、Spring Boot、SQLite、BCrypt、JWT，不增加依赖或修改表结构。

开始时保留上一任务所有未提交修改与未跟踪的 PROJECT_OVERVIEW.md。此次没有执行 Git 提交、没有修改正式用户 lyc 的密码或管理员角色。测试仅使用 backend/target 下的隔离数据库。

## 实现与主要文件

- 新增 frontend/src/views/Profile.vue，复用原管理布局。通过已验证的共享用户状态展示 ID、用户名、昵称、角色，顶栏增加个人中心入口，路由为 /profile，普通用户与管理员均可访问，但要求登录。
- 新增前端 API changePassword，发送 POST /api/auth/password；原密码、新密码、确认密码为页面内存字段，离开或成功后清理，不写 localStorage。请求等待时禁用表单，成功清理当前会话并返回登录页。旧请求不能清理另一个新登录会话或在页面离开后继续跳转。
- auth-validation.js 增加 passwordChangeErrors，复用注册的 passwordError，要求新密码与原密码不同、两次新密码完全一致，不裁剪有效密码中的空格。
- AuthData 增加 ChangePasswordRequest；AuthController 使用拦截器确认的用户 ID 调用 AuthService.changePassword，不能指定目标账号。成功使用现有统一响应，demo=false、data=null。
- AuthService 复用同一密码合法性校验：6–64 位、非全空白、UTF-8 不超过 72 字节。原密码错误返回 400，避免把一次输入错误当成登录失效。新密码用 BCrypt 保存。
- UserRepository.updatePassword 使用 id + previousHash + 账号有效条件进行原子更新，只改 password_hash/updated_at，防止并发请求覆盖已更新的密码；更新失败返回 409。
- JWT 新增 credential 状态标记，以私有签名密钥对用户 ID/当前 BCrypt 哈希做 HMAC，鉴权时与当前数据库对照，改密即使发生在同一秒也会使旧 token 失效。token 中不放明文密码或 BCrypt 哈希，无需添加数据库列。
- 新增 frontend/tests/profile.test.js，扩展 backend/src/test/java/com/hdr/backend/AuthApiTests.java。README、数据库/API 文档、项目概览及历史索引同步。

## 实际测试与结果

先增加测试并执行：新改密接口尚不存在，预期 400 实际 500；前端缺少 passwordChangeErrors 导出。实现后执行完整回归。

```powershell
# backend
$env:MAVEN_USER_HOME="$PWD\target\local-maven"
.\mvnw.cmd -o -B -ntp '-Dmaven.repo.local=target/local-maven/repository' '-DargLine=-Djdk.net.unixdomain.tmpdir=.' test
# frontend
node --test tests/*.test.js
npm run build
```

| 验证 | 实际结果 |
| --- | --- |
| 后端编译与完整测试 | 23 项通过，0 failures/errors，所有 Spring 测试使用 target 下数据库 |
| 密码修改回归 | 原密码错误、短密码、纯空白、多字节超限、与原密码相同均拒绝；拒绝后哈希未变化；成功后哈希更新、ADMIN 角色保留 |
| 会话与密码 | 修改前两个登录取得的 token 均失效；旧密码登录 401，新密码可登录并访问 /me；无效凭证不能改密；有效密码首尾空格保留 |
| 前端单元测试 | 7 项通过，含个人中心原密码、新密码、确认密码规则及原会话回归 |
| 前端构建 | 成功，仍有既有大包提示；最后的小修和文档完成后再次构建核验 |
| 浏览器 | 未登录访问 /profile 跳转登录；普通测试账号登录后回个人中心，账号信息、角色、顶栏入口和三项表单正常；接口改密后刷新旧浏览器会话回到登录页 |
| 真实 HTTP | 15173 Vite→18080 Spring Boot 对一次性测试账号执行改密；成功，旧 token 401，旧密码登录 401，新密码登录成功 |

浏览器主要核对页面与会话行为；实际密码变更由隔离测试账号的 HTTP 请求执行，没有在正式账号上人工试改，也没有把浏览器按钮的完整提交流程宣称为单独验证通过。没有重新运行 Python 推理或训练测试，模型代码、数据和权重未变。

证据在 backend/target/profile-red.log、profile-tests.log、profile-http-result.json、surefire-reports，以及 frontend/node_modules/.cache/profile-build.log，均为可清理产物，不保存登录 token 或真实账号密码。

## 进程管理

启动前 8000/8080/5173/18080/15173 均无监听。本次只启动备用 Java 18080（会话47340、包装PID29528、监听PID66744，数据库 target/profile-ui-users.db）与 Vite 15173（会话15443、包装PID39324，运行时代理到18080）。未修改正式 Vite 配置，没有启动 Python。

PID、创建时间、命令及子进程记录在 target/profile-processes.json；结束后通过原会话 Ctrl+C 停止，对照身份核验 remainingOwned=[]，最终上述五个端口均无监听，结果见 target/profile-cleanup.json。没有停止未知或用户启动的服务。

## 使用与限制

登录后从顶栏进入个人中心。新密码规则与注册一致，修改成功必须重新登录；升级前缺少 credential 标记的旧 token 同样需要重新登录。lyc 的现有管理员角色保持不变。

当前只支持查看账号信息及修改自己的密码，不增加昵称编辑、邮箱、头像、忘记密码、管理员重置他人密码或通用 token 撤销列表。后续有需求再扩展，不把这些功能提前做成无效入口。

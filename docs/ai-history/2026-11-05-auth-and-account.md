# 账号体系开发记录：注册登录、鉴权、个人中心与注销

记录范围：2026-11-04 至 2026-11-05，Asia/Shanghai。本文件按用户要求合并原 auth-pages、auth-backend、profile-password、account-cancellation 四份记录（2026-11-04-auth-pages.md、2026-11-04-auth-backend.md、2026-11-05-profile-password.md、2026-11-05-account-cancellation.md），去除重复说明，保留各阶段的实际验证与更正原因。以下“历史阶段”描述当时状态，当前行为以第一节及实体删除修正为准。

## 当前功能与契约

- Vue PC端提供注册、登录、可信身份恢复、个人中心、改密与本人注销；管理员可在用户管理页注销普通用户，不能通过该入口注销管理员。Android“我的”复用同一账号与API，支持资料、改密与本人注销。
- Java21 / Spring Boot4.1.2 / SQLite，密码为BCrypt，JWT为HS256、默认24小时。注册固定USER，不允许客户端指定权限；用户名3–32位字母/数字/下划线，昵称最多32字符，密码6–64位且UTF-8不超过72字节，拒绝纯空白但保留有效首尾空格。
- `/api/**`除健康、注册、登录外均验证Bearer签名、issuer、过期时间、uid/subject和当前数据库账号状态；角色以数据库为准。`/api/auth/me`不返回密码摘要。未设置JWT_SECRET时使用每次启动生成的私有随机密钥，重启后旧凭证失效，不把密钥写入文档或Git。
- credential标记使用私有签名密钥对用户ID与当前BCrypt摘要计算HMAC，JWT不包含密码或BCrypt摘要；改密后所有旧Token立即失效。原密码错误400，并发哈希变化409，成功后当前端清会话重新登录。
- **注销直接删除sys_user记录并释放用户名**。同名重新注册是新账号、新ID、USER角色，不继承旧模型或权限；旧Token即使用户名相同也不能访问新账号。SQLite模型创建者/识别用户关联置空，模型和识别历史保留；文件训练历史仍使用原ID，不转给同名新用户。不自动取消已受理训练。
- 自助注销验证当前密码并在界面输入“注销”确认；对象只取服务端认证身份，不接受目标ID。管理员注销普通用户需确认，服务层检查ADMIN，SQL再次限制USER目标。PC请求绑定确认时Token；Android以会话快照/代次隔离迟到请求，成功只清理对应会话。

| API | 当前用途 |
| --- | --- |
| POST /api/auth/register | 创建普通账号；仅仍存在的用户名重复返回409 |
| POST /api/auth/login | 验证密码并签发JWT |
| GET /api/auth/me | 返回当前有效身份 |
| POST /api/auth/password | 原密码/新密码改密，成功后重新登录 |
| POST /api/auth/deactivate | `{password}`验证后物理删除本人，所有角色可用 |
| DELETE /api/users/{id} | 管理员物理删除普通用户；ADMIN目标403，缺失目标404 |

## 主要实现位置

- 后端：AuthData、AuthController、AuthService、AuthConfig、UserController、UserRepository、GlobalExceptionHandler。注册/改密/注销共用现有密码和身份体系，统一ApiResponse；请求体缺失/损坏400、不支持媒体类型415，不把认证错误提示为图片上传错误。
- PC：Login/Register/Profile/Users、AccountCancellation、auth-session/auth-validation、Axios封装、路由守卫与AdminLayout。身份不信任localStorage旧用户缓存；先/me再进入保护页。退出/过期/跨标签Token变化清状态，待处理旧响应不能恢复身份；重定向限站内地址，离开或成功后清密码字段。
- Android：feature/account、HdrRepository、SessionStore、Endpoints、ClientRules；Token使用Keystore AES/GCM加密且不参与备份，密码不落盘。客户端基础架构、手写交互及运行环境另见[Android记录](2026-11-05-android-client.md)，不在此重复。
- 数据库：UserDeletionMigration与schema.sql处理旧表/旧注销行；测试均指定backend/target下隔离库，不使用backend/data真实账号。

## 历史阶段与已执行验证

### 11月4日：注册/登录初版

先完成独立/login、/register页面、Element Plus表单、Axios提交、loading/错误提示及登录跳转；当时后端接口未实现，只有前端构建验证，未声称真实登录成功。随后实现Spring JDBC注册、BCrypt与JWT签发，加入spring-security-crypto（Boot管理版本）、java-jwt4.5.0，数据库路径可通过app.db.path覆盖。

后端当时18项测试通过，前端构建通过，未做该阶段浏览器联调。SQLite唯一约束异常未被翻译为DataIntegrityViolationException时曾返回500，修正为查重及UNIQUE错误映射409。随后顶栏展示本地用户缓存和退出，仍无可信身份验证；这项旧设计已被下一阶段替换，不能作为当前安全策略。

### 11月5日：注册边界与可信鉴权

修复“空白密码能注册却不能登录”、UTF-8/BCrypt长度、JSON/415错误类型；加/me与Spring MVC拦截器、数据库角色与账号有效性校验，移除公开固定签名密钥。前端登录先确认/me，丢弃不可信hdr_user缓存，保护所有管理路由，普通用户不能进入用户管理。会话过期定时清理、退出/跨标签变更隔离旧请求。Python HTTP验证脚本仅补HDR_API_TOKEN，不改推理或权重。

当时Java22项、PC Node6项及构建通过；浏览器实际验证注册、短密码拦截、登录、刷新恢复、普通账号管理页阻断和退出。没有实际等待24小时或额外验证跨标签事件；过期及旧响应以单元/接口测试为依据。本轮Python上游不可用，概览显示503，未把真实推理记为通过。

隔离端口15173→18080、target/ui-auth-test-users.db；未停止用户已有服务。缺失依赖从本机.m2只读复制到项目target缓存，不改全局环境或依赖版本。测试证据：auth-fix-red.log、auth-fix-tests.log、auth-full-tests.log、surefire-reports、前端.cache/auth-fix-build.log。auth-path-red.log对应新增路径用例当时实际已通过，不代表曾失败。服务身份/退出证据在target/auth-fix-processes.json及auth-fix-cleanup.json，本次服务已退出，用户服务退出原因未确定，未对其执行清理。

### 11月5日：个人中心与修改密码

新增/profile及顶栏入口，展示已确认的账号信息；原密码、新密码与确认密码只在内存保存。UserRepository按id+previousHash+有效状态原子更新，角色及其他用户不变；加入credential标记确保同秒改密也使旧Token失效。先新增回归复现缺路由/校验导出，再实现。

当时Java23项、PC7项及构建通过：错误原密码、短/空白/多字节超限/相同新密码均拒绝且摘要不变；成功后哈希更新、ADMIN保留，两个旧会话失效，旧密码401，新密码可登录，密码空格保留。浏览器验证资料/表单/路由及旧会话刷新回登录；实际改密由隔离HTTP请求执行，没有把浏览器按钮完整提交宣称为独立验证通过。证据：target/profile-red.log、profile-tests.log、profile-http-result.json、profile-processes.json、profile-cleanup.json，前端.cache/profile-build.log。隔离Java会话47340/Vite15443均已退出，未启动Python，未改真实lyc凭据。

### 11月5日：注销初版（已被下节修正）

实现PC管理员注销普通用户、PC/Android本人注销及确认/密码校验。初版错误选择了deleted=1/status=0软删除并保留用户名，造成注销后同名不能注册；用户明确要求实体删除后，本策略已废止。

初版当时Java28项、PC8项、Android6项通过，PC构建、Android App/设备测试APK编译及Lint（0错误15警告）通过。这些结果包括“用户名继续占用409”，只属于旧版验证，不证明当前需求正确。浏览器在隔离库实际验证错误密码不注销、正确本人注销返回登录、管理员取消保留目标、确认后普通用户从列表消失，捕获warn/error为空。数据库当时确认软删除标记，未改真实账号。

证据：backend/target/cancellation-red-http.log、cancellation-tests.log、cancellation-browser-results.json；frontend_android/.gradle/cancellation-red.log、cancellation-verification.log及app/build报告。Java终端18263（wrapper53008/Java7600）、Vite79441（wrapper61952）均通过原终端退出，身份与清理见cancellation-processes.json/cancellation-cleanup.json。独立只读复核未发现当时约定下的实现错误，但未动态测试确认框期间换账号/迟到UI响应。Android只编译，ADB无连接设备，收尾检测到Medium_Phone AVD但未启动。

## 11月5日续修：实体删除与同名注册

目标：修正上述软删除策略并合并功能重合文档，不另建碎片记录。

1. 先将HTTP回归改为“sys_user行不存在、同名注册200、新ID、新USER角色、旧Token401”，在旧实现上3项均失败（仍留1行）。
2. UserRepository保留密码哈希/目标角色条件，在事务内真正DELETE。SQLite暂缓该事务外键检查，删除成功后才将model.created_by、recognition_record.user_id置空；条件不匹配不改历史，异常整笔回滚。
3. 新schema的model.created_by允许NULL。旧表在SQL初始化后经单连接事务迁移：只移除该列NOT NULL，保留原列/约束、索引、触发器与AUTOINCREMENT最高值，避免旧模型ID重用。迁移期间仅该连接暂停外键，提交前foreign_key_check，失败回滚，结束恢复外键。
4. 启动清理全部旧deleted=1账号及相关引用，释放此前已注销的用户名；不清理deleted=0的正常/停用账号。旧ID不复用，因此同名新账号不取得原JSON训练任务、模型或权限。
5. 同步PC与Android提示为实体删除/可重注册；更新数据库设计和使用文档。将四份来源归并本文件，更新索引/引用及AGENTS文档约定；在线训练、Android基础、早期SQLite建库等独立主题保留。

### 本次实际结果

- Java完整编译与测试：**31项全部通过**，证据backend/target/hard-delete-tests.log。覆盖本人/管理员删除、重复/越权/错误密码保护、同名注册、旧Token不复活、原管理员同名注册仅USER、关联模型/识别历史保留与置空、新用户不继承旧历史、过期哈希不改引用；迁移用旧结构fixture验证循环引用、旧注销清理、幂等、索引/触发器/模型序列保留及预存非法外键时DDL/数据一并回滚。
- PC：8项Node测试及npm run build通过；保留既有大包警告。本次未重跑浏览器注销交互，上节浏览器记录是初版，不作为本次物理删除验收。
- Android：本次6项测试通过，更新提示后的Debug APK构建及Lint通过（47秒、0错误15警告），证据frontend_android/.gradle/hard-delete-verification.log。手机端未做本轮设备交互验收。
- 文档归并检查：4份来源已移除；9份历史/使用Markdown相对链接校验0处断链，旧索引已替换，11月5日仅保留账号体系、在线训练、Android基础三个独立主题。AGENTS与目录README明确优先同主题追加。
- 本轮仅运行测试随机端口，没有额外启动常驻服务。Maven/Gradle结束退出码0，核对remainingOwned=[]，见backend/target/hard-delete-cleanup.json；未关闭用户服务，检查时5173/PID50512仍在，8000/8080/备用端口无监听。清理本次Gradle遗留socket及一次工作目录错误产生的根target空缓存锁目录，没有修改项目外文件。
- 独立只读代码复核未发现本轮范围的确切缺陷；复核本身没有运行测试，不能替代上述实际执行结果。
- 全部验证使用target及.gradle隔离产物，没有对真实用户库手工执行DELETE或试注销。新版启动会执行旧记录清理，请由用户重启Spring Boot加载新版；无需重建数据库，手机端重新Run安装新版提示。

## 通用验证命令与边界

在backend使用已有项目缓存：`./mvnw.cmd -o -B -ntp -Dmaven.repo.local=target/local-maven/repository -DargLine=-Djdk.net.unixdomain.tmpdir=. test`；MAVEN_USER_HOME指向backend/target/local-maven。Windows Java临时socket问题仅用当前命令参数处理，不改全局环境。在frontend执行`node --test tests/*.test.js`、`npm run build`。Android使用现有Gradle/SDK；测试环境缓存与临时init脚本在已忽略.gradle/，普通启动方法见该目录README。

未增加本次npm/Maven/Android依赖，未改Conda、Python模型/权重、.gitignore或根README；不执行commit/push/reset。所有记录均不保存密码、Token或签名密钥。

未实现：找回密码、邮箱/头像/昵称编辑、管理员重置他人密码、刷新Token、通用服务端退出黑名单、账号恢复及审计日志。Android设备交互未作为本次通过项；数据库历史匿名化不等同于删除训练文件。完整接口规则见[数据库/API文档](../database-and-api-design.md)。

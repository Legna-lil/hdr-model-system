# Android 手写数字客户端

## 任务目标与设计

只读参考根目录《手写数字识别项目.docx》（用户称《手写数字识别.docx》，实际文件名不同）。实现 Kotlin + Jetpack Compose 手机端：数字识别与“我的”两个主页面，注册/登录、真实用户资料、改密、服务地址/连接检查，以及单数字手写、提交、置信度/十类概率/模型展示、清空/撤销/重新书写。

沿用现有 Spring Boot API，不改变 Java/Python 业务；手机仅连接 Java。采用 data（HTTP/仓库/加密会话）、feature（识别笔画与页面状态、账号状态）、ui（页面/公用组件）、app（组装）分层。页面不直接发网络请求；后台请求使用协程，ViewModel 保留旋转后的状态。笔画用归一化坐标，PNG 使用与显示相同的线宽和白底黑字。编辑笔画/退出/更换服务后旧结果失效，迟到请求不得恢复旧身份或旧识别结果。

默认模拟器地址 http://10.0.2.2:8080；支持设置电脑局域网地址供真机使用。Debug 允许本地 HTTP，Release 使用 HTTPS。Token 用 Android Keystore AES/GCM 加密存储，密码不持久化，会话不参与备份。启动时通过 /auth/me 确认身份，401 清理会话；改密成功后重新登录。

## 实施计划与验证标准

1. 先编写账号验证、地址校验、笔画撤销/空白/版本隔离测试，再实现基础数据层及真实接口。验证：JUnit 与接口契约检查。
2. 实现独立识别与账号状态、两个主页面和账号表单。验证：APK 编译、可用设备上的交互与网络联调（设备不可用则明确记录）。
3. 回归、同步手机端使用说明及本记录，核对只读文档、原业务和已暂存用户文件不被误改，不提交Git，不保留本次服务。

## 初始状态

Android 为新建 Compose 模板；app 源码与版本目录已由用户暂存，其余部分未跟踪。保留现有 AGP 9.4.1、Gradle 9.6.0、Kotlin 2.2.10、compile/target SDK37、minSDK24。不重新初始化，不修改用户 SDK 路径或全局环境。

## 实际结果

已实现两个主页面及全部本次要求。手机通过统一仓库和HTTP封装调用真实Java接口，不维护假概率或假账号。新增HdrApplication组装、ApiClient/HdrRepository/SessionStore、ClientRules、AccountViewModel/AccountScreen、Drawing/InkRenderer/RecognitionViewModel/RecognitionScreen/HandwritingPad及通用表单组件。Manifest补充网络权限、禁用会话备份，Debug单独允许本地HTTP；模板主题改为浅蓝管理系统配色。无Java/Python/PC业务代码变更。

新增Android依赖仅lifecycle-runtime-compose与lifecycle-viewmodel-ktx，均沿用2.11.0；HTTP使用系统HttpURLConnection/JSON，不增加第三方网络或依赖注入框架。Java/npm/Conda依赖未变，Gradle/AGP/Kotlin/SDK版本和local.properties未改。用户原暂存区未执行add/reset/restore等操作；源码修改在工作区，用户需自行review后暂存。

## 实际验证

- 先写账号/地址/笔画测试，首次执行因Java临时socket路径和离线缺AAPT2阻塞，未取得功能测试失败断言；环境处理后完成实现与实际回归，不把环境失败称为业务测试通过。
- 最终执行 `:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug`，BUILD SUCCESSFUL（40秒）。JVM测试共5项（4项新增+1项原模板），0失败、0错误；检查UTF-8密码字节限制/保留空格、改密确认、非法服务地址、整笔撤销/清空/中断笔画及版本变化。
- Debug App及设备测试APK编译成功；App约12MB，路径frontend_android/app/build/outputs/apk/debug/app-debug.apk。3项新设备测试覆盖加密Token及启动身份未缓存、旧请求不能恢复/清理新会话、PNG白底黑字像素、真实HttpURLConnection的multipart/Bearer/401清会话。**设备测试仅编译，没有运行。**
- Lint最终0 errors、15 warnings，主要为原模板未使用颜色/重复label、可更新Kotlin版本、可选KTX写法；没有为了消除提示升级构建版本或清理无关资源。
- ADB设备列表为空，已有AVD列表也为空；没有下载系统镜像、新建模拟器或冒称完成App画面/手势/旋转/运行时权限实际验证。上述交互须后续接设备按README验收。
- 实际在18080启动Java隔离测试实例，app.db.path=target/android-e2e-users.db，调用用户已运行的Python8000只做推理。用桌面HTTP提交真实注册、登录、me、模型查询、multipart PNG识别和改密：注册/登录/资料200；digit-7.png返回7、10项概率、lenet-mnist-001；原密码错误400，正确改密200，旧Token及旧密码401，新密码登录200。不接触真实lyc账号及backend/data数据库。**这是API契约联调，不等同于设备运行。**
- 测试证据：frontend_android/.gradle/android-verification.log、android-api-results.json、android-cleanup.json；JUnit结果及Lint报告在app/build/。均为已忽略的本地输出，不记录密码或Token。

## 代码复核与平台处理

- 独立只读复核发现取消旧协程后finally可能解除新任务busy/checking，以及登录revision变化可能污染未认证健康检查。账号操作/健康检查加入代次隔离，health仅比较服务地址；复核确认修正。设备回归补充旧快照logout不能清除新会话断言，但未在设备执行。
- 目标SDK37需Android17局域网运行时权限，Manifest声明ACCESS_LOCAL_NETWORK，App提供授权和系统设置入口，返回应用时重新检查；初始网络连接在权限可用后进行。官方资料：https://developer.android.com/privacy-and-security/local-network-permission 。权限流程编译通过，未做设备测试。
- 用户服务8000/PID76748、8080/PID57524、5173/PID21188及原ADB5037/PID60376保持运行；本次只新增18080隔离实例，终端会话57874，Java PID21596、wrapper54412，进程身份记录在.gradle/android-e2e-processes.json。已通过原终端Ctrl+C退出，最终18080无监听，本次Gradle daemon全部退出，没有关闭用户服务。
- 全部Gradle验证缓存置于frontend_android/.gradle/user-home，使用已有JDK25。设置本次进程JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=.解决Windows临时socket错误，退出后清理三枚已核实为本次创建的残留socket文件。不修改全局环境。
- 官方Maven下载Kotlin编译器极慢，镜像获取同版本到项目缓存；临时init脚本在.gradle/引入项目内编译器仓库及Maven镜像，补齐工具后离线验证。正式settings.gradle.kts/仓库配置未改。编译器SHA1为6882d39ef03b18879c1a5d2a83c2212361bed5fe；这只是验证环境细节，不是App启动前提。
- 说明书SHA-256为CCB5DA3393CD34FA113E12F189A1C767B7BDC79661049503B81A7B526E791C41，前后完全一致。未改根README、AGENTS、任何.gitignore、业务后端或PC/Python源码，未commit/push。

## 使用与下一步

Android Studio打开frontend_android，先运行已有Python，再运行Java；手机无需Vite。“我的”设置模拟器地址http://10.0.2.2:8080，真机改为电脑局域网IPv4或自行配置adb reverse；Debug运行。注册成功后切到登录，写一个数字提交即可查看真实结果。“我的”可改密和检查连接；更换服务会退出，模型服务故障明确报错。详见frontend_android/README.md。

下一步优先连接真实设备或现有模拟器，完成完整手势、旋转、网络断开、401、改密和API37权限验收。未来可新增识别历史/相机等独立feature，沿用repository和会话层。本次不实现多数字、离线模型、相机/相册、手机训练管理或动态模型切换。Release仅支持有效HTTPS，未构建签名发布版，也未部署任何远端服务。


## 2026-11-05续作：Medium Phone单屏识别与仪表盘

### 目标与改动

用户提供纸张画布与1大9小仪表盘参考图，要求Medium Phone不下滑即可同时看到画布、撤销/清空/开始识别三个按钮和结果。本次沿用本记录追加，不新建AI历史文件。

- RecognitionScreen拆出无状态RecognitionWorkspace，以实际可用高度先分配结果区和48dp按钮，再将剩余区域分配给方形画布（最大300dp）；移除识别页纵向滚动。宽横屏使用画布/结果双列。MainActivity只缩小识别页顶部标题，个人中心布局不变。
- 新PredictionDashboard：270度圆弧，主预测绿色大表盘显示数字和置信度，余下九类按真实概率排序显示小表盘，合计完整0–9。未识别/清空时使用问号和横线，不编造数字/概率；显示当前或本次推理模型，保留刷新入口和概率说明。
- 加载/错误使用固定提示区域，不把结果向下挤；长提示可点击展开。三个按钮始终同一行，清空同时承担重新书写；识别中禁重复提交，原清空/编辑后结果失效逻辑不变。
- HandwritingPad使用尺寸及回调参数，rememberUpdatedState与pointerInput(Unit)防止重组中断手势。纸张横线和顶部装订点仅显示，InkRenderer仍生成原白底黑字PNG，坐标/笔宽/预处理/API/ViewModel未改。
- 新RecognitionLayoutTest验证完整视口边界、占位/加载/清空、真实触摸与整笔撤销。重组回归将down、move、up分批注入，中间waitForIdle；不是只批量注入整段手势。

### 实际验证

- Medium Phone已由用户运行，设备emulator-5554，1080×2400、density420、font_scale1.0。本次不新建/重启模拟器，不启动或停止Java/Python/PC服务。
- 先写布局测试，旧代码缺RecognitionWorkspace/新画布回调接口导致编译失败，日志.gradle/recognition-ui-red.log；初版实现后实际构建通过。修正本次新增Modifier默认值Lint建议后，最终App、测试APK、6项JVM测试、Lint均通过（.gradle/recognition-final-build.log，51秒，0错误15项既有警告）。没有新增依赖或改Gradle/SDK版本。
- Gradle connectedDebugAndroidTest因独立离线缓存缺com.android.tools.utp:gradle-work-action:32.4.1，未运行设备用例，不能称该命令通过。改用现有SDK的adb install -r -t保留数据更新App/测试APK，然后am instrument只执行RecognitionLayoutTest。
- 两项设备测试实际通过，最终日志.gradle/recognition-device-final.log：OK (2 tests)，6.609秒。覆盖画布/三个按钮/模型标识/十个表盘全部可见、所有表盘下边界位于底部导航上方、画布宽高相等；加载时禁提交、清空恢复无结果；跨重组连续手势仍是同一笔，撤销整笔后为空。界面截图已实际查看，无需下滑即可看完整结果。
- 测试截图.gradle/recognition-dashboard.png与recognition-empty.png中明确标注“UI布局测试·示例概率”，只验证展示与布局，不是模型准确率或真实推理结果；示例状态只在androidTest，未注入正式App。未在本轮重复模型训练/推理或账号操作测试。
- 已用-r更新主App而非卸载重装，验证此前存在的hdr_session.xml仍在，未读取其内容，未清数据。临时测试包此前不存在，测试后只卸载该.test包，并清理本次生成的示例缓存PNG；保留导出到项目.gradle的证据，重新打开主MainActivity交给用户。详见recognition-device-before.json与recognition-device-cleanup.json。
- 独立只读复核未发现本次明确功能缺陷；关于重组回归的建议已落实并重跑通过。仅验证当前Medium Phone竖屏/默认字体，横屏有适配代码但未专项设备验收；极端小视口/大字体不作未经验证的单屏保证。

### 收尾与边界

本次只改Android识别UI/标题/设备测试、Android README和本节，不改API、账号注销、后端、Python或模型。未提交Git。模拟器和ADB为用户原有进程，保留运行；临时Gradle进程与本次构建socket清理另有.gradle/recognition-cleanup.json记录。正式App不会显示布局测试的固定概率，仍由真实接口返回结果。

## 2026-11-22 追加：安卓显示模型名称

- 切换列表、当前模型和本次识别结果使用 `/api/models` 的名称。一次目录请求同时读取选项与当前模型，单数字和数字串结果均按实际推理模型 ID 查名称。
- 历史记录按每条记录原有的模型 ID 匹配同一目录。未能取得名称时仍显示原 ID，例如已删除的模型。切换请求继续提交原 ID。
- 8 项 Android 本地单元测试通过，其中两项覆盖预测模型与当前模型不同时的名称、历史匹配与回退。Debug 应用和测试 APK 均构建成功，未在设备上运行仪器测试。

## 2026-11-23 追加：安卓界面与单屏识别

- 目标是提高安卓端的视觉一致性，并在 Medium Phone 上让画布、操作和结果同时可见。使用暖白、墨紫和薄荷绿，统一浅色与深色主题、导航图标、圆角卡片和控件。
- 识别页重排模式切换、上传及模型入口。根据可用高度给画布和结果分配空间，竖屏上下排列，横向空间充足时左右排列。单数字保持方形画布，数字串保持宽画布和逐位查看。点阵只用于显示，上传与手写图片仍使用原有识别流程。登录和注册改为分段切换，历史与个人中心同步调整信息层级。
- 8 项 JVM 测试通过，Debug 应用、测试 APK 和 Lint 构建成功。Lint 为 0 错误、17 警告。在隔离的 Medium Phone（1080×2400、420 dpi）上运行 3 项 Compose 测试，覆盖无纵向滚动、单数字与八位数字串仪表盘、逐位切换和撤销。使用独立模拟接口验证完整导航下的登录、个人中心、画布操作、结果和历史展示，另检查了注册表单；未使用真实账号或模型。
- 截图和设备测试结果保存在忽略目录 `frontend_android/.gradle/ui-polish-device/`。横屏和系统大字体模式未进行设备专项验证。

## 2026-11-30 追加：仅 PC 网页管理员可切换识别模型

- PC 数字识别页按已确认的账号角色显示模型下拉和切换按钮。Android 移除切换按钮、选择弹窗和写请求，保留当前模型、识别结果和历史中的模型名称。
- Spring Boot 在执行激活前限制管理员角色，并拒绝标记为 Android 的请求。成功切换仍只更新操作管理员账号的模型选择。普通账号可继续识别。
- Spring Boot 测试 71 项通过。权限回归覆盖网页管理员成功、普通账号或 Android 管理员收到 403、拒绝时不调用模型服务且原选择保留。前端 34 项测试与构建通过，并用 Chrome 分别验证两类账号的入口显示。Android 12 项 JVM 单元测试和 Debug APK 构建通过，本次未运行安卓设备测试。

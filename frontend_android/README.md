# HDR Android 客户端

Kotlin + Jetpack Compose 原生手机端，包含“数字识别”和“我的”两个入口。复用项目 Java/Python 服务及PC账号，不在手机内置模型或维护演示识别结果。

## 已实现

- 单数字0–9触摸手写、整笔撤销、清空、重新书写；白底黑字PNG通过multipart上传。Medium Phone竖屏下画布、三个操作按钮及1大9小概率仪表盘在一屏显示，无需下滑。
- 识别数字、置信度、十类概率、本次推理模型；当前活跃模型可单独刷新。
- 注册、登录、真实资料、退出、修改密码、自助注销；401清理会话，改密成功需重新登录，注销后无法再登录。
- Spring Boot健康检查、可编辑服务根地址；更换服务后清理旧身份和识别结果。
- Token以Android Keystore AES/GCM加密保存，不保存密码、不备份会话；启动时通过服务重新确认身份。
- 旋转时ViewModel保留笔画/结果与请求状态；密码输入框不做持久化保存。

## 本地运行

1. 在PyCharm运行model-service/main.py，使用已有hdr-model Conda环境，监听127.0.0.1:8000。
2. 在IntelliJ运行backend的BackendApplication，监听8080。无需启动WebStorm/Vite，手机直接请求Java。
3. Android Studio **打开本目录frontend_android**，保留已有SDK路径和项目构建版本。当前为AGP9.4.1、Gradle9.6.0、Kotlin2.2.10、compile/target SDK37、minSDK24，Gradle JDK按现有工程使用JDK25。
4. Sync完成后选择app、Debug、Android设备/模拟器，点击Run。命令行也可在本目录运行 `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug`。
5. “我的”中填写服务根地址，不含/api。模拟器默认 `http://10.0.2.2:8080`，该地址映射电脑本机；手机自己的localhost不代表电脑。[模拟器网络说明](https://developer.android.com/studio/run/emulator-networking-address)
6. 真机与电脑连接同一Wi-Fi，填写例如 `http://192.168.1.100:8080`（换成实际电脑IPv4）。确保Java监听局域网接口且防火墙允许所需端口；无需向手机开放Python8000端口。可通过USB执行 `adb reverse tcp:8080 tcp:8080` 后使用 `http://127.0.0.1:8080`，该映射由开发者自行管理。
7. Android17/API37及以上点击App的“授权本地网络”；拒绝后可从“系统设置”进入应用权限重新授权。SDK37目标应用访问局域网需要该运行时权限。[官方说明](https://developer.android.com/privacy-and-security/local-network-permission)
8. Debug允许本地HTTP；Release没有启用明文流量，需使用有效HTTPS后端。此任务不搭建远程服务或修改防火墙。

Debug APK：`app/build/outputs/apk/debug/app-debug.apk`。首次建议先“检查连接”，再注册/登录，回到识别页写数字并提交。前后端服务在运行期间保持开启。

Windows若Gradle报告Unable to establish loopback connection，可仅在当前PowerShell设置 `$env:JAVA_TOOL_OPTIONS='-Djdk.net.unixdomain.tmpdir=.'` 后重试，不必修改全局配置。本轮为避免写入用户Gradle缓存，验证使用项目内独立缓存；相关临时脚本与日志在已忽略的.gradle/，不属于正常启动所需文件。

## 架构与扩展

| 路径 | 职责 |
| --- | --- |
| MainActivity / HdrApplication | 底部导航、运行时权限、应用级依赖组装 |
| data/ApiClient、Endpoints | HTTP超时、统一响应、Bearer、multipart、集中接口路径 |
| data/HdrRepository | 账号/模型/识别业务契约、响应校验、失效会话处理 |
| data/SessionStore | 加密Token、服务地址、身份状态及异步请求代次隔离 |
| feature/account | 独立账号状态、登录注册/个人中心界面 |
| feature/recognition | 笔画模型、PNG导出、独立识别状态及界面 |
| core / ui/components / ui/theme | 校验规则、通用表单/提示、主题 |

UI不直接构造URL或解析JSON；网络请求在IO协程执行。页面通过ViewModel观察StateFlow并以生命周期感知方式收集，避免因重组重复发请求。笔画使用归一化坐标，与显示尺寸解耦；编辑笔画/退出/换服务立即废弃旧结果。未来加识别历史、拍照或其他页面，新增对应feature及仓库方法即可，不必在Activity堆业务；当前不增加数据库、训练管理或模型切换入口。

## API

`GET /api/health`、`POST /api/auth/register`、`POST /api/auth/login`、`GET /api/auth/me`、`POST /api/auth/password`、`POST /api/auth/deactivate`、`GET /api/models`、`POST /api/recognition/predict`。除健康检查/注册/登录外均带Bearer；识别上传字段为file。所有结果来自后端，不做假识别或离线成功兜底。

## 验证与边界

当前6项JVM测试通过，Lint为0错误、15项既有警告，App和测试APK编译通过。Medium Phone（1080×2400、density420、字体1.0）实际运行2项识别页设备回归并通过：画布、三按钮、全部概率表盘和模型标识在导航上方完整显示；加载/清空，以及跨重组连续书写/整笔撤销。截图使用明确标记的测试概率，正式页面仍请求真实模型。账号、Keystore及HTTP设备fixture用例本次仅编译，未运行；桌面HTTP契约已在隔离库验证，不等同于这些设备用例通过。详见现有Android AI历史的单屏UI续作节。

人工验收建议：注册登录→写数字并提交→检查10概率和模型→撤销/清空/重新书写→旋转→退出重登→改密验证旧凭据失效→切换地址→停止自己启动的服务检查错误提示→在API37设备拒绝/授予局域网权限。设备可用后在本目录运行 `./gradlew.bat :app:connectedDebugAndroidTest`。

连接成功只代表Spring Boot健康；模型信息查询和识别请求仍可能因Python不可用而失败。置信度不保证正确，原模型MNIST测试准确率不等于手机自然手写准确率。不支持多数字、拍照/相册、离线推理、识别历史或训练操作。

“我的”→“注销账号”：输入当前密码和“注销”，确认弹窗后提交。注销会物理删除用户记录，旧会话失效；同名可以重新注册为全新账号，不继承旧权限或历史。模型及识别历史保留并解除数据库账号关联，界面无恢复入口。失败显示后端原因；成功后清理加密会话与旧识别状态。管理员在手机端也只能注销自己，管理其他用户使用PC端。注销不会自动取消已受理的训练任务。

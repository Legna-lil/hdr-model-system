# 注册 / 登录页面设计

- 任务日期：2026-11-04（Asia/Shanghai）。
- 技术栈：Vue 3 + Vite + Element Plus + Vue Router + Axios。

## 1. 任务目标与范围

新增简单的注册、登录页面（`/register`、`/login`），位于管理后台布局之外，包含表单校验、提交与跳转。范围仅为前端页面设计；后端 `POST /api/auth/register`、`POST /api/auth/login` 在 `docs/database-and-api-design.md` 中仍标为规划，尚未实现，因此页面提交目前会收到后端错误提示，页面上也明确标注了这一点。

## 2. 修改内容

| 文件 | 改动 |
| --- | --- |
| frontend/src/views/Login.vue | 新增：登录页，用户名/密码校验、回车提交、loading 状态、错误提示、注册与返回链接 |
| frontend/src/views/Register.vue | 新增：注册页，用户名格式校验（3–32 位字母数字下划线）、昵称可选、密码与确认密码一致校验 |
| frontend/src/router/index.js | 新增 `/login`、`/register` 两条独立路由 |
| frontend/src/api/index.js | 新增 `api.register`、`api.login`，对应 `/api/auth/register`、`/api/auth/login` |

登录成功后若后端返回 `token`（字符串或对象中的 token 字段），暂存到 `localStorage` 的 `hdr_token` 键；其余登录态、路由守卫等尚未引入。

## 3. 实际测试及结果

| 检查 | 结果 |
| --- | --- |
| 前端 `npm run build` | 成功，生成 Login/Register 对应 chunk，仅保留既有大包体积提示 |

未做浏览器人工冒烟验证；后端接口未实现，未执行真实注册/登录联调。

## 4. 遗留问题

1. 后端注册/登录接口未实现，页面目前无法完成真实登录；实现后需同步后端校验规则（用户名、密码 BCrypt、JWT 等）。
2. 未接入登录态管理（token 使用、路由守卫、退出登录）。
3. 登录/注册页未与顶栏等现有入口关联，暂只可通过 URL 访问。

## 5. 同日追加：顶栏登录态展示与退出

### 任务目标

登录成功后，管理后台顶栏右上角由「登录 / 注册」切换为当前用户名（优先昵称）与「退出」按钮；退出后清除本地登录态并回到登录页。后端已实现签发但无鉴权校验（无 `/api/auth/me`），因此登录态以本地 `localStorage` 为准。

### 修改内容

- `frontend/src/views/Login.vue`：登录成功时除 `hdr_token` 外，把返回的 `user` 对象存入 `localStorage.hdr_user`。
- `frontend/src/layouts/AdminLayout.vue`：顶栏按登录态条件渲染用户名与「退出」按钮；退出清空 `hdr_token`、`hdr_user` 并跳转 `/login`；未登录时保持「登录 / 注册」入口。

### 实际测试及结果

| 检查 | 结果 |
| --- | --- |
| 前端 `npm run build` | 成功 |

未做浏览器人工冒烟验证。

### 遗留问题

登录态完全依赖本地存储，刷新后仍可显示，但 token 未做服务端校验；后续接入鉴权后应以后端校验结果为准并处理 token 过期。

## 6. 2026-11-05 追加：可信登录态与页面保护

上文为 11 月 4 日的历史状态；本节替代「纯本地登录态、无守卫」限制，不删除原记录。

- 新增 utils/auth-session.js、auth-validation.js 和 stores/auth.js：本地只保存 token，丢弃旧 hdr_user 缓存。通过后端 /api/auth/me 获取当前身份；在页面导航时重新确认，不把本地昵称或 role 当作权限证明。
- api/index.js 为受保护请求携带 Bearer token，401 清理与该请求对应的会话，避免旧请求清掉新登录；403 保留登录态并显示后端权限提示。
- router/index.js 保护管理页面，未登录跳转登录并保留内部目标地址；用户管理要求 ADMIN。前端守卫只控制导航，真正权限在后端校验。
- Login.vue 成功后先确认 /me，再跳转；缺 token 不再显示成功。Register.vue 同步密码长度、空白和 UTF-8 字节约束。密码不做 trim。登录重定向仅允许内部地址。
- AdminLayout.vue 使用服务端确认的共享用户状态显示昵称和退出按钮；退出清 token，跨标签 token 变化清理状态。会话过期定时清理，刷新时重新校验。正在等待的旧身份响应不能在退出后恢复登录。
- Users.vue 改为“仅管理员可访问”，移除与当前实现矛盾的“无登录权限系统”标签。

实际验证：node --test tests/*.test.js 共 6 项全部通过；npm run build 成功，只有既有大包提示。使用 15173→18080 和 target/ui-auth-test-users.db 进行真实浏览器注册、短密码拦截、登录、刷新身份恢复、普通用户访问用户管理被阻断、退出后回登录页的检查。未在浏览器等待 24 小时；过期清理和旧响应竞态由前端单元测试、后端过期 token 接口测试覆盖。未额外在浏览器验证跨标签事件。

无新增前端依赖。后端完整验证、进程管理、JWT_SECRET 配置及剩余限制见同目录 auth-backend 的 2026-11-05 追加节。退出仍为本机 token 清理，未增加服务端撤销接口。

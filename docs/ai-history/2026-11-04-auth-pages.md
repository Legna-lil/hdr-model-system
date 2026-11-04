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

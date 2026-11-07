<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import { auth } from '../stores/auth.js'
import { safeRedirect } from '../utils/auth-validation.js'

const router = useRouter()
const route = useRoute()
const formRef = ref()
const loading = ref(false)
const form = reactive({ username: '', password: '' })
const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

async function submit() {
  if (loading.value) return
  try { await formRef.value.validate() } catch { return }
  loading.value = true
  try {
    const data = await api.login({ username: form.username.trim(), password: form.password })
    if (!data?.token) throw new Error('登录响应缺少 token，请重试')
    auth.setToken(data.token)
    if (!await auth.ensureUser()) throw new Error('登录状态无效，请重试')
    ElMessage.success('登录成功')
    router.push(safeRedirect(route.query.redirect))
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth">
    <aside class="auth-side">
      <RouterLink class="brand" to="/" style="color: var(--rail-ink)">
        <span class="brand-mark">H</span>
        <span class="brand-text"><b>HDR Console</b><small>手写数字识别系统</small></span>
      </RouterLink>
      <div class="auth-message">
        <b>训练、评估、登记、识别，<br>记在同一条记录里。</b>
        <p>本地 LeNet 推理、真实训练历史与 SQLite 账号。演示数据始终单独标注，不冒充真实使用量。</p>
      </div>
      <div class="auth-facts">
        <span>WEEK 01 · 本地开发环境</span>
        <span>Vue 3 · Spring Boot · FastAPI</span>
      </div>
    </aside>

    <main class="auth-main">
      <div class="auth-form">
        <h1>登录</h1>
        <p class="auth-sub">使用课程项目账号进入管理控制台</p>
        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" placeholder="请输入用户名" maxlength="32" clearable />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" />
          </el-form-item>
          <el-button class="auth-submit" type="primary" :loading="loading" @click="submit">登录</el-button>
        </el-form>
        <div class="auth-links">
          <RouterLink to="/register">还没有账号？注册</RouterLink>
          <RouterLink to="/">返回控制台</RouterLink>
        </div>
        <p class="muted" style="margin-top: 14px">没有默认管理员；首次使用请先注册账号，再由维护者在数据库中提升角色。</p>
      </div>
    </main>
  </div>
</template>

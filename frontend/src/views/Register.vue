<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import { passwordError } from '../utils/auth-validation.js'

const router = useRouter()
const formRef = ref()
const loading = ref(false)
const form = reactive({ username: '', nickname: '', password: '', confirmPassword: '' })
const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_]{3,32}$/, message: '用户名为 3–32 位字母、数字或下划线', trigger: 'blur' },
  ],
  nickname: [{ max: 32, message: '昵称不能超过 32 个字符', trigger: 'blur' }],
  password: [{ validator: (_rule, value, callback) => { const error = passwordError(value); callback(error ? new Error(error) : undefined) }, trigger: 'blur' }],
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    { validator: (rule, value, callback) => value === form.password ? callback() : callback(new Error('两次输入的密码不一致')), trigger: 'blur' },
  ],
}

async function submit() {
  if (loading.value) return
  try { await formRef.value.validate() } catch { return }
  loading.value = true
  try {
    await api.register({ username: form.username.trim(), nickname: form.nickname.trim() || null, password: form.password })
    ElMessage.success('注册成功，请登录')
    router.push('/login')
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
        <b>一个新账号，<br>从一次识别开始。</b>
        <p>注册账号固定为普通用户；训练与监控对登录用户开放，用户管理仅管理员可见。</p>
      </div>
      <div class="auth-facts">
        <span>WEEK 01 · 本地开发环境</span>
        <span>Vue 3 · Spring Boot · FastAPI</span>
      </div>
    </aside>

    <main class="auth-main">
      <div class="auth-form">
        <h1>注册</h1>
        <p class="auth-sub">用户名 3–32 位字母、数字或下划线，密码 6–64 位</p>
        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" placeholder="3–32 位字母、数字或下划线" maxlength="32" clearable />
          </el-form-item>
          <el-form-item label="昵称（可选）" prop="nickname">
            <el-input v-model="form.nickname" placeholder="请输入昵称" maxlength="32" clearable />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" />
          </el-form-item>
          <el-form-item label="确认密码" prop="confirmPassword">
            <el-input v-model="form.confirmPassword" type="password" show-password placeholder="请再次输入密码" />
          </el-form-item>
          <el-button class="auth-submit" type="primary" :loading="loading" @click="submit">注册</el-button>
        </el-form>
        <div class="auth-links">
          <RouterLink to="/login">已有账号？登录</RouterLink>
          <RouterLink to="/">返回控制台</RouterLink>
        </div>
      </div>
    </main>
  </div>
</template>

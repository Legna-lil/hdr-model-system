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
  <div class="auth-wrap">
    <el-card class="auth-card" shadow="never">
      <div class="auth-brand"><b>H</b><div><h2>HDR Console</h2><p>手写数字识别系统 · 登录</p></div></div>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
        <el-form-item label="用户名" prop="username"><el-input v-model="form.username" placeholder="请输入用户名" maxlength="32" clearable/></el-form-item>
        <el-form-item label="密码" prop="password"><el-input v-model="form.password" type="password" show-password placeholder="请输入密码"/></el-form-item>
        <el-button class="auth-submit" type="primary" :loading="loading" @click="submit">登 录</el-button>
      </el-form>
      <div class="auth-links"><RouterLink to="/register">还没有账号？立即注册</RouterLink><RouterLink class="auth-back" to="/">返回控制台</RouterLink></div>
    </el-card>
  </div>
</template>

<style scoped>
.auth-wrap{min-height:100vh;display:flex;align-items:center;justify-content:center;background:linear-gradient(135deg,#eef3fc 0%,#f4f6fa 45%,#e8f0fb 100%);padding:24px}
.auth-card{width:420px;max-width:100%;border-radius:14px;border:1px solid #e8ecf3;box-shadow:0 12px 40px rgba(35,50,74,.08)}
.auth-brand{display:flex;align-items:center;gap:12px}
.auth-brand b{background:#4676ed;color:#fff;border-radius:12px;width:44px;height:44px;display:flex;align-items:center;justify-content:center;font-size:24px}
.auth-brand h2{margin:0;font-size:20px}
.auth-brand p{margin:2px 0 0;color:#8b96a9;font-size:12px}
.auth-submit{width:100%;margin-top:4px}
.auth-links{margin-top:16px;display:flex;justify-content:space-between;font-size:13px;color:#66738a}
.auth-back{color:#98a1b3}
</style>

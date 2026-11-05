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
  <div class="auth-wrap">
    <el-card class="auth-card" shadow="never">
      <div class="auth-brand"><b>H</b><div><h2>HDR Console</h2><p>手写数字识别系统 · 注册</p></div></div>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
        <el-form-item label="用户名" prop="username"><el-input v-model="form.username" placeholder="3–32 位字母、数字或下划线" maxlength="32" clearable/></el-form-item>
        <el-form-item label="昵称（可选）" prop="nickname"><el-input v-model="form.nickname" placeholder="请输入昵称" maxlength="32" clearable/></el-form-item>
        <el-form-item label="密码" prop="password"><el-input v-model="form.password" type="password" show-password placeholder="请输入密码"/></el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword"><el-input v-model="form.confirmPassword" type="password" show-password placeholder="请再次输入密码"/></el-form-item>
        <el-button class="auth-submit" type="primary" :loading="loading" @click="submit">注 册</el-button>
      </el-form>
      <div class="auth-links"><RouterLink to="/login">已有账号？去登录</RouterLink><RouterLink class="auth-back" to="/">返回控制台</RouterLink></div>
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

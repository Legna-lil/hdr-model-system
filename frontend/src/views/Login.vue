<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import { auth } from '../stores/auth.js'
import { safeRedirect } from '../utils/auth-validation.js'
import AuthLayout from '../layouts/AuthLayout.vue'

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
  <AuthLayout title="登录" description="使用你的账号进入手写数字识别控制台。">
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @keyup.enter="submit">
      <el-form-item label="用户名" prop="username">
        <el-input v-model="form.username" placeholder="请输入用户名" maxlength="32" autocomplete="username" clearable />
      </el-form-item>
      <el-form-item label="密码" prop="password">
        <el-input v-model="form.password" type="password" autocomplete="current-password" show-password placeholder="请输入密码" />
      </el-form-item>
      <el-button class="access-submit" type="primary" :loading="loading" @click="submit">登录</el-button>
    </el-form>
    <template #links>
      <RouterLink to="/register">还没有账号？注册</RouterLink>
      <RouterLink to="/">返回控制台</RouterLink>
    </template>
    <template #note>
      <p class="access-note">如需管理员权限，请先注册，再联系维护者分配角色。</p>
    </template>
  </AuthLayout>
</template>

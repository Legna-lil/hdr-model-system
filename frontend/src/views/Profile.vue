<script setup>
import { onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { auth } from '../stores/auth.js'
import { changePassword } from '../api/index.js'
import { passwordChangeErrors } from '../utils/auth-validation.js'
import AccountCancellation from '../components/AccountCancellation.vue'

const router = useRouter()
const user = auth.user
const formRef = ref()
const loading = ref(false)
let disposed = false
const params = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const rules = Object.fromEntries(Object.keys(params).map(field => [field, [{
  validator: (_rule, _value, callback) => {
    const message = passwordChangeErrors(params)[field]
    callback(message ? new Error(message) : undefined)
  }, trigger: 'blur',
}]]))
function clearPasswords() { Object.assign(params, { oldPassword: '', newPassword: '', confirmPassword: '' }) }
onBeforeUnmount(() => { disposed = true; clearPasswords() })

async function submit() {
  if (loading.value) return
  loading.value = true
  try {
    await formRef.value.validate()
  } catch { loading.value = false; return }
  const token = auth.getToken()
  try {
    await changePassword({ oldPassword: params.oldPassword, newPassword: params.newPassword })
    clearPasswords()
    const sameSession = auth.getToken() === token
    auth.clear(token)
    if (disposed || !sameSession) return
    ElMessage.success('密码修改成功，请使用新密码重新登录')
    router.replace('/login')
  } catch (error) {
    if (!disposed) ElMessage.error(error.message)
  } finally { loading.value = false }
}
</script>

<template>
  <div class="two-columns">
    <section class="panel">
      <h3>账号信息</h3>
      <el-descriptions v-if="user" :column="1" border>
        <el-descriptions-item label="用户 ID">{{ user.id }}</el-descriptions-item>
        <el-descriptions-item label="用户名">{{ user.username }}</el-descriptions-item>
        <el-descriptions-item label="昵称">{{ user.nickname || '未设置' }}</el-descriptions-item>
        <el-descriptions-item label="角色">{{ user.role === 'ADMIN' ? '管理员' : '普通用户' }}</el-descriptions-item>
      </el-descriptions>
      <p class="muted">账号信息来自服务端，角色由管理员维护。</p>
    </section>
    <section class="panel">
      <h3>修改密码</h3>
      <p class="muted">密码需为 6–64 位，不能全部为空白，UTF-8 编码不超过 72 字节。修改成功后需重新登录。</p>
      <el-form ref="formRef" :model="params" :rules="rules" label-position="top" :disabled="loading" @submit.prevent="submit">
        <el-form-item label="原密码" prop="oldPassword"><el-input v-model="params.oldPassword" type="password" show-password autocomplete="current-password" /></el-form-item>
        <el-form-item label="新密码" prop="newPassword"><el-input v-model="params.newPassword" type="password" show-password autocomplete="new-password" /></el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword"><el-input v-model="params.confirmPassword" type="password" show-password autocomplete="new-password" /></el-form-item>
        <el-button type="primary" native-type="submit" :loading="loading">修改密码</el-button>
      </el-form>
    </section>
  </div>
  <AccountCancellation />
</template>

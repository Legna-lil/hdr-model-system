<script setup>
import { onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { auth } from '../stores/auth.js'
import { changePassword } from '../api/index.js'
import { passwordChangeErrors } from '../utils/auth-validation.js'
import AccountCancellation from '../components/AccountCancellation.vue'
import PageHeader from '../components/PageHeader.vue'
import Stamp from '../components/Stamp.vue'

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
  <PageHeader title="个人中心" desc="当前登录账号的信息；修改密码会让此前签发的全部会话失效。">
    <template #actions><Stamp state="done" text="已认证" /></template>
  </PageHeader>

  <div class="page-body">
    <div class="split">
      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">账号信息</h2>
          <span class="panel-meta">来自服务端</span>
        </div>
        <div class="panel-body">
          <dl v-if="user" class="fields is-pairs">
            <div><dt>用户名</dt><dd class="mono">{{ user.username }}</dd></div>
            <div><dt>昵称</dt><dd>{{ user.nickname || '未设置' }}</dd></div>
            <div><dt>角色</dt><dd>{{ user.role === 'ADMIN' ? '管理员' : '普通用户' }}</dd></div>
            <div><dt>用户 ID</dt><dd class="mono">{{ user.id }}</dd></div>
          </dl>
          <p class="muted" style="margin-top: 16px">角色由管理员在数据库中维护，页面不提供自助修改。</p>
        </div>
      </section>

      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">修改密码</h2>
          <span class="panel-meta">修改后需重新登录</span>
        </div>
        <div class="panel-body">
          <el-form ref="formRef" :model="params" :rules="rules" label-position="top" :disabled="loading" @submit.prevent="submit">
            <el-form-item label="原密码" prop="oldPassword">
              <el-input v-model="params.oldPassword" type="password" show-password autocomplete="current-password" />
            </el-form-item>
            <el-form-item label="新密码" prop="newPassword">
              <el-input v-model="params.newPassword" type="password" show-password autocomplete="new-password" />
            </el-form-item>
            <el-form-item label="确认新密码" prop="confirmPassword">
              <el-input v-model="params.confirmPassword" type="password" show-password autocomplete="new-password" />
            </el-form-item>
            <p class="muted" style="margin-bottom: 12px">密码需为 6–64 位，不能全部为空白，UTF-8 编码不超过 72 字节。</p>
            <el-button type="primary" native-type="submit" :loading="loading">修改密码</el-button>
          </el-form>
        </div>
      </section>
    </div>

    <AccountCancellation />
  </div>
</template>

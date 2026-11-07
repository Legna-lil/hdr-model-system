<script setup>
import { onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { auth } from '../stores/auth.js'
import { deactivateAccount } from '../api/index.js'
import { cancellationErrors } from '../utils/auth-validation.js'

const router = useRouter()
const visible = ref(false), busy = ref(false), error = ref('')
const form = reactive({ password: '', confirmation: '' })
let token, disposed = false
function clear() { form.password = ''; form.confirmation = ''; error.value = '' }
function open() { clear(); token = auth.getToken(); visible.value = true }
onBeforeUnmount(() => { disposed = true; clear() })
async function submit() {
  if (busy.value) return
  error.value = Object.values(cancellationErrors(form))[0] || ''
  if (error.value) return
  if (!token || auth.getToken() !== token) { error.value = '登录状态已变化，请重新打开确认窗口'; return }
  busy.value = true
  try {
    await deactivateAccount({ password: form.password }, token)
    clear()
    const sameSession = auth.getToken() === token
    auth.clear(token)
    if (disposed || !sameSession) return
    visible.value = false
    ElMessage.success('账号已注销，无法再使用该账号登录')
    router.replace('/login')
  } catch (e) { if (!disposed && auth.getToken() === token) error.value = e.message }
  finally { busy.value = false }
}
</script>

<template>
  <section class="panel">
    <div class="panel-head">
      <h2 class="panel-title">注销账号</h2>
      <span class="panel-meta" style="color: var(--bad)">不可撤销</span>
    </div>
    <div class="panel-body row is-between" style="align-items: flex-start; gap: 24px">
      <p class="prose">
        注销将删除用户记录，PC 与手机端的旧会话立即失效。同名可重新注册为全新账号，不继承旧数据或权限；模型及识别历史保留并解除账号关联。
      </p>
      <el-button plain style="flex: none" @click="open">注销我的账号</el-button>
    </div>
  </section>

  <el-dialog v-model="visible" title="确认注销当前账号" width="min(480px, 92vw)" :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy" @closed="clear">
    <p style="margin-bottom: 14px">
      即将注销：<strong>{{ auth.user.value?.username }}</strong>。这不是退出登录，确认后将无法继续使用该账号。
    </p>
    <div v-if="error" class="notice" role="alert" style="margin-bottom: 14px">
      <span class="notice-mark" />
      <div><b>无法注销</b><p class="muted" style="margin-top: 2px">{{ error }}</p></div>
    </div>
    <el-form label-position="top" :disabled="busy" @submit.prevent="submit">
      <el-form-item label="当前密码">
        <el-input v-model="form.password" type="password" show-password autocomplete="current-password" />
      </el-form-item>
      <el-form-item label="输入「注销」确认">
        <el-input v-model="form.confirmation" placeholder="注销" autocomplete="off" />
      </el-form-item>
      <div class="row" style="justify-content: flex-end">
        <el-button :disabled="busy" @click="visible = false">取消</el-button>
        <el-button type="danger" native-type="submit" :loading="busy">确认注销账号</el-button>
      </div>
    </el-form>
  </el-dialog>
</template>

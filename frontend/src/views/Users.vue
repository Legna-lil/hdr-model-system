<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, deactivateUser } from '../api'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
const search=ref('');const {data,loading,error,reload}=useRemote(()=>api.users(search.value))
const deletingId = ref(null)
let disposed = false
onBeforeUnmount(() => { disposed = true })
async function deactivate(row) {
  if (deletingId.value !== null || row.role !== 'USER') return
  const token = auth.getToken()
  deletingId.value = row.id
  try {
    await ElMessageBox.confirm(`确定注销普通用户“${row.username}”？用户记录将被删除，旧会话失效；同名可重新注册为全新账号。模型及识别历史保留并解除账号关联。`, '注销普通用户', {
      type: 'warning', confirmButtonText: '确认注销', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger',
    })
    if (disposed || !token || auth.getToken() !== token) return
    await deactivateUser(row.id, token)
    if (disposed || auth.getToken() !== token) return
    ElMessage.success('普通用户已注销')
    await reload()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close' && !disposed && auth.getToken() === token) ElMessage.error(e.message)
  } finally { deletingId.value = null }
}
</script>
<template><section class="panel"><div class="panel-head"><h3>用户列表</h3><el-tag type="info">SQLite 持久化 · 仅管理员可访问</el-tag></div><form class="search" @submit.prevent="reload"><el-input v-model="search" placeholder="搜索用户名" maxlength="50" clearable @clear="reload"/><el-button native-type="submit" type="primary" :loading="loading">搜索</el-button></form><RemoteState :loading="loading" :error="error" :empty="data?.length===0" @retry="reload"><el-table :data="data || []"><el-table-column prop="id" label="ID"/><el-table-column prop="username" label="用户名"/><el-table-column prop="nickname" label="昵称"/><el-table-column label="角色"><template #default="{row}"><el-tag :type="row.role==='ADMIN'?'warning':'info'">{{row.role==='ADMIN'?'管理员':'普通用户'}}</el-tag></template></el-table-column><el-table-column label="账号状态"><template #default="{row}"><el-tag :type="row.status===1?'success':'info'">{{row.status===1?'启用':'停用'}}</el-tag></template></el-table-column><el-table-column prop="createdAt" label="创建时间"/><el-table-column label="操作" min-width="130"><template #default="{row}"><el-button v-if="row.role === 'USER'" type="danger" link :loading="deletingId === row.id" :disabled="deletingId !== null" @click="deactivate(row)">注销账号</el-button><span v-else class="muted">管理员受保护</span></template></el-table-column></el-table></RemoteState></section></template>

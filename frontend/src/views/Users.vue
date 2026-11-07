<script setup>
import { onBeforeUnmount, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, deactivateUser } from '../api'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import SourceMark from '../components/SourceMark.vue'
import AppIcon from '../components/AppIcon.vue'

const search = ref('')
const { data, loading, error, reload } = useRemote(() => api.users(search.value))
const deletingId = ref(null)
let disposed = false
onBeforeUnmount(() => { disposed = true })

async function deactivate(row) {
  if (deletingId.value !== null || row.role !== 'USER') return
  const token = auth.getToken()
  deletingId.value = row.id
  try {
    await ElMessageBox.confirm(
      `确定注销普通用户「${row.username}」？用户记录将被删除，旧会话立即失效；同名可重新注册为全新账号。模型及识别历史保留并解除账号关联。`,
      '注销普通用户',
      { type: 'warning', confirmButtonText: '确认注销', cancelButtonText: '取消', confirmButtonClass: 'el-button--danger' },
    )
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

<template>
  <PageHeader title="用户管理" desc="账号来自本地 SQLite；管理员账号受保护，只能注销普通用户。">
    <template #actions>
      <form class="toolbar" @submit.prevent="reload">
        <el-input v-model="search" placeholder="搜索用户名" maxlength="50" clearable style="width: 220px" @clear="reload">
          <template #prefix><AppIcon name="search" :size="14" /></template>
        </el-input>
        <el-button native-type="submit" :loading="loading">搜索</el-button>
      </form>
    </template>
  </PageHeader>

  <div class="page-body">
    <RemoteState :loading="loading" :error="error" :empty="data?.length === 0" empty-title="没有匹配的账号" @retry="reload">
      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">用户列表</h2>
          <span class="panel-meta">
            <SourceMark kind="real" text="SQLite 持久化" />
            <span>{{ data?.length || 0 }} 个账号</span>
          </span>
        </div>
        <div class="table-frame">
          <table class="grid">
            <thead>
              <tr>
                <th>用户名</th>
                <th>昵称</th>
                <th>角色</th>
                <th>账号状态</th>
                <th>创建时间</th>
                <th style="text-align: right">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in data || []" :key="row.id">
                <td class="is-key mono">{{ row.username }}</td>
                <td>{{ row.nickname || '—' }}</td>
                <td>
                  <span :class="{ 'is-admin': row.role === 'ADMIN' }">{{ row.role === 'ADMIN' ? '管理员' : '普通用户' }}</span>
                </td>
                <td>
                  <span class="status" :data-state="row.status === 1 ? 'done' : 'cancelled'">
                    {{ row.status === 1 ? '启用' : '停用' }}
                  </span>
                </td>
                <td class="mono">{{ row.createdAt }}</td>
                <td style="text-align: right">
                  <el-button
                    v-if="row.role === 'USER'"
                    link
                    :loading="deletingId === row.id"
                    :disabled="deletingId !== null"
                    @click="deactivate(row)"
                  >注销账号</el-button>
                  <span v-else class="muted">管理员受保护</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="panel-foot">
          <span>注销会删除用户记录并释放用户名；模型与识别历史保留，但不再关联账号。</span>
          <span class="mono">ID · SQLite</span>
        </div>
      </section>
    </RemoteState>
  </div>
</template>

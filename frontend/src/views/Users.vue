<script setup>
import { ref } from 'vue'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
const search=ref('');const {data,loading,error,reload}=useRemote(()=>api.users(search.value))
</script>
<template><section class="panel"><div class="panel-head"><h3>用户列表</h3><el-tag type="info">演示账号 · 无登录权限系统</el-tag></div><form class="search" @submit.prevent="reload"><el-input v-model="search" placeholder="搜索用户名" maxlength="50" clearable @clear="reload"/><el-button native-type="submit" type="primary" :loading="loading">搜索</el-button></form><RemoteState :loading="loading" :error="error" :empty="data?.length===0" @retry="reload"><el-table :data="data || []"><el-table-column prop="id" label="ID"/><el-table-column prop="username" label="用户名"/><el-table-column prop="role" label="角色"/><el-table-column label="账号状态"><template #default="{row}"><el-tag :type="row.status==='正常'?'success':'info'">{{row.status}}</el-tag></template></el-table-column><el-table-column prop="createdAt" label="创建日期"/></el-table></RemoteState></section></template>

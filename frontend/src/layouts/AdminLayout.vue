<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { pages } from '../router'
import { useSystemStore } from '../stores/system'
const route=useRoute(),router=useRouter(),system=useSystemStore(),currentUser=ref(null)
function loadUser(){ try{ currentUser.value=JSON.parse(localStorage.getItem('hdr_user')) }catch{ currentUser.value=null } }
function logout(){ localStorage.removeItem('hdr_token');localStorage.removeItem('hdr_user');currentUser.value=null;router.push('/login') }
onMounted(()=>{ system.check();loadUser() })
</script>
<template><div class="shell"><aside><div class="brand"><b>H</b><div>HDR Console<small>手写数字识别系统</small></div></div><div class="nav-label">工作空间</div><nav><RouterLink v-for="([path,title],i) in pages" :key="path" :to="'/'+path"><span class="nav-icon">{{['◫','⚙','◷','▤','✎','♙','▥'][i]}}</span>{{title}}</RouterLink></nav><div class="aside-foot">课程项目 · WEEK 01<br><small>本地开发 / 演示环境</small></div></aside><div class="workspace"><header class="topbar"><span>管理控制台 <span class="muted">/ PC 工作空间</span></span><div class="topbar-right"><el-button text @click="system.check"><i :class="['dot',system.online?'online':'']"></i>{{system.online===null?'检查服务':system.online?'后端已连接':'后端未连接'}} · 刷新</el-button><template v-if="currentUser"><span class="auth-user">{{currentUser.nickname||currentUser.username}}</span><el-button text class="auth-entry" @click="logout">退出</el-button></template><RouterLink v-else class="auth-entry" to="/login">登录 / 注册</RouterLink></div></header><main><el-breadcrumb separator="/"><el-breadcrumb-item>工作空间</el-breadcrumb-item><el-breadcrumb-item>{{route.meta.title}}</el-breadcrumb-item></el-breadcrumb><div class="page-heading"><div><h1>{{route.meta.title}}</h1><p>手写数字识别系统 · 第一阶段管理平台</p></div><el-tag effect="plain">WEEK 01</el-tag></div><el-alert class="demo-banner" title="数字识别、历史实验与模型信息来自本地 Python；用户来自本地 SQLite；识别统计仍为演示数据。在线训练与模型切换尚未接入。" type="info" show-icon :closable="false"/><RouterView /></main><footer>HDR MODEL SYSTEM <span>本地开发 · Vue 3 + Spring Boot</span></footer></div></div></template>
<style scoped>
.topbar-right{display:flex;align-items:center;gap:14px}
.auth-entry{font-size:13px;color:#4676ed}
.auth-user{font-size:13px;font-weight:600;color:#23324a}
</style>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { navGroups } from '../router'
import { useSystemStore } from '../stores/system'
import { auth } from '../stores/auth.js'
import AppIcon from '../components/AppIcon.vue'

const route = useRoute()
const router = useRouter()
const system = useSystemStore()
const currentUser = auth.user
const lastCheck = ref('')

const serviceState = computed(() => (system.online === null ? 'unknown' : system.online ? 'on' : 'off'))
const serviceText = computed(() =>
  system.online === null ? '正在检查服务' : system.online ? '后端已连接' : '后端未连接',
)
const roleText = computed(() => (currentUser.value?.role === 'ADMIN' ? '管理员' : '普通用户'))
const displayName = computed(() => currentUser.value?.nickname || currentUser.value?.username || '')

async function refreshStatus() {
  await system.check()
  lastCheck.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
}

function logout() {
  auth.clear()
  router.replace('/login')
}

function revealActiveNav() {
  if (window.innerWidth > 720) return
  requestAnimationFrame(() => {
    document.querySelector('.nav-item.is-active')?.scrollIntoView({ block: 'nearest', inline: 'center' })
  })
}

watch(() => route.path, revealActiveNav)

onMounted(() => {
  refreshStatus()
  setTimeout(revealActiveNav, 150)
})
</script>

<template>
  <div class="shell">
    <aside class="rail">
      <RouterLink class="brand" to="/dashboard" aria-label="HDR Console 首页">
        <span class="brand-mark" aria-hidden="true">H</span>
        <span class="brand-text">
          <b>HDR Console</b>
          <small>手写数字识别系统</small>
        </span>
      </RouterLink>

      <nav class="rail-nav" aria-label="主导航">
        <div v-for="group in navGroups" :key="group.label" class="nav-group">
          <span class="nav-group-label">{{ group.label }}</span>
          <RouterLink
            v-for="page in group.items"
            :key="page.path"
            :to="'/' + page.path"
            class="nav-item"
            active-class="is-active"
          >
            <AppIcon :name="page.icon" />
            <span>{{ page.title }}</span>
            <i v-if="route.path === '/' + page.path" class="nav-current" aria-hidden="true" />
          </RouterLink>
        </div>
      </nav>

    </aside>

    <div class="workspace">
      <header class="topbar">
        <div class="service">
          <span class="sdot" :class="'is-' + serviceState" />
          <span>{{ serviceText }}</span>
          <span v-if="lastCheck" class="service-time">同步 {{ lastCheck }}</span>
          <button class="link-btn" type="button" @click="refreshStatus">刷新</button>
        </div>
        <div class="topbar-actions">
          <template v-if="currentUser">
            <RouterLink class="topbar-user" to="/profile" title="个人中心">
              {{ displayName }}
              <span class="role">{{ roleText }}</span>
            </RouterLink>
            <button class="link-btn" type="button" @click="logout">退出</button>
          </template>
          <RouterLink v-else class="topbar-link" to="/login">登录 / 注册</RouterLink>
        </div>
      </header>

      <main class="content">
        <RouterView />
      </main>

    </div>
  </div>
</template>

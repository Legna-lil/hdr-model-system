<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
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
const railNav = ref(null)
const narrowNav = window.matchMedia('(max-width: 720px)')

const serviceState = computed(() => (system.online === null ? 'unknown' : system.online ? 'on' : 'off'))
const serviceText = computed(() =>
  system.online === null ? '正在检查服务' : system.online ? '后端已连接' : '后端未连接',
)
const roleText = computed(() => (currentUser.value?.role === 'ADMIN' ? '管理员' : '普通用户'))
const displayName = computed(() => currentUser.value?.nickname || currentUser.value?.username || '')
const initial = computed(() => Array.from(displayName.value)[0]?.toUpperCase() || 'U')
const visibleGroups = computed(() => navGroups.map(group => ({
  ...group,
  items: group.items.filter(page => page.path !== 'users' || currentUser.value?.role === 'ADMIN'),
})))

const currentGroup = computed(() => route.meta.group || '运行')
const groupLanding = computed(() => {
  const group = visibleGroups.value.find(item => item.label === currentGroup.value)
  return group?.items[0] ? '/' + group.items[0].path : '/dashboard'
})
const help = computed(() => route.meta.help || { desc: '', tips: [] })
const helpOpen = ref(false)

async function refreshStatus() {
  await system.check()
  lastCheck.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
}

function logout() {
  auth.clear()
  router.replace('/login')
}

function revealActiveNav() {
  if (!narrowNav.matches) return
  requestAnimationFrame(() => {
    const nav = railNav.value
    const item = nav?.querySelector('.nav-item.is-active')
    if (!item) return
    const navBounds = nav.getBoundingClientRect()
    const itemBounds = item.getBoundingClientRect()
    nav.scrollLeft += itemBounds.left - navBounds.left - (navBounds.width - itemBounds.width) / 2
  })
}

watch(() => route.path, revealActiveNav)

onMounted(() => {
  refreshStatus()
  revealActiveNav()
  narrowNav.addEventListener('change', revealActiveNav)
})
onBeforeUnmount(() => narrowNav.removeEventListener('change', revealActiveNav))
</script>

<template>
  <div class="shell">
    <aside class="rail">
      <RouterLink class="brand" to="/dashboard" aria-label="HDR Console 首页">
        <span class="brand-mark" aria-hidden="true"><AppIcon name="recognition" :size="22" /></span>
        <span class="brand-text">
          <b>HDR Console</b>
          <small>手写数字识别系统</small>
        </span>
      </RouterLink>

      <nav ref="railNav" class="rail-nav" aria-label="主导航">
        <div v-for="group in visibleGroups" :key="group.label" class="nav-group">
          <span class="nav-group-label">{{ group.label }}</span>
          <RouterLink
            v-for="page in group.items"
            :key="page.path"
            :to="'/' + page.path"
            :aria-label="page.title"
            :title="page.title"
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
        <nav class="breadcrumbs" aria-label="当前位置">
          <RouterLink :to="groupLanding">{{ currentGroup }}</RouterLink>
          <span aria-hidden="true">/</span>
          <span aria-current="page">{{ route.meta.title }}</span>
          <button
            class="help-btn"
            type="button"
            aria-label="查看本页功能说明"
            title="本页功能说明"
            @click="helpOpen = true"
          >
            <AppIcon name="info" :size="15" />
          </button>
        </nav>
        <div class="topbar-actions">
          <div class="service">
            <span class="service-state" role="status" :title="lastCheck ? '同步 ' + lastCheck : ''">
              <span class="sdot" :class="'is-' + serviceState" />
              {{ serviceText }}
            </span>
            <button class="topbar-icon" type="button" aria-label="刷新服务状态" title="刷新服务状态" @click="refreshStatus">
              <AppIcon name="refresh" :size="16" />
            </button>
          </div>
          <template v-if="currentUser">
            <RouterLink class="topbar-user" to="/profile" title="个人中心" :aria-label="'个人中心 · ' + displayName">
              <span class="account-avatar" aria-hidden="true">{{ initial }}</span>
              <span class="account-name">{{ displayName }}</span>
              <span class="role">{{ roleText }}</span>
            </RouterLink>
            <button class="topbar-icon" type="button" aria-label="退出登录" title="退出登录" @click="logout">
              <AppIcon name="logout" :size="17" />
            </button>
          </template>
          <RouterLink v-else class="topbar-link" to="/login">登录 / 注册</RouterLink>
        </div>
      </header>

      <main class="content">
        <RouterView />
      </main>

      <el-dialog v-model="helpOpen" :title="route.meta.title" width="min(520px, 92vw)" append-to-body>
        <div class="help-body">
          <p class="help-desc">{{ help.desc }}</p>
          <ul v-if="help.tips?.length" class="help-tips">
            <li v-for="tip in help.tips" :key="tip">{{ tip }}</li>
          </ul>
        </div>
        <template #footer>
          <el-button type="primary" @click="helpOpen = false">知道了</el-button>
        </template>
      </el-dialog>

    </div>
  </div>
</template>

<style scoped>
.breadcrumbs {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--ink-3);
  font-size: 13px;
  white-space: nowrap;
}

.breadcrumbs a { color: inherit; text-decoration: none; }
.breadcrumbs a:hover { color: var(--accent); }
.breadcrumbs [aria-current] { color: var(--ink); font-weight: 600; }

.help-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  margin-left: 2px;
  padding: 0;
  border: 1px solid var(--rule);
  border-radius: 50%;
  background: var(--paper);
  color: var(--ink-3);
  cursor: pointer;
  transition: color 140ms ease, border-color 140ms ease, background 140ms ease;
}

.help-btn:hover {
  color: var(--accent-deep);
  border-color: var(--accent);
  background: var(--accent-soft);
}

.help-body {
  display: grid;
  gap: 14px;
}

.help-desc {
  color: var(--ink-2);
  font-size: 13.5px;
  line-height: 1.7;
}

.help-tips {
  display: grid;
  gap: 7px;
  margin: 0;
  padding-left: 18px;
  color: var(--ink-3);
  font-size: 12.5px;
  line-height: 1.65;
}

.help-tips li::marker {
  color: var(--accent);
}

.service { gap: 4px; }

.service-state,
.account-avatar,
.topbar-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.service-state {
  gap: 8px;
  padding: 5px 9px;
  border: 1px solid var(--rule);
  border-radius: 20px;
  background: var(--inset);
  white-space: nowrap;
}

.topbar-icon {
  width: 32px;
  height: 32px;
  border: 0;
  border-radius: var(--control-radius);
  color: var(--ink-3);
  background: transparent;
  cursor: pointer;
}

.topbar-icon:hover { background: var(--accent-soft); color: var(--accent-deep); }

.account-avatar {
  width: 30px;
  height: 30px;
  flex: none;
  border-radius: 50%;
  color: var(--accent-deep);
  background: var(--accent-soft);
  font-weight: 700;
}

.account-name {
  max-width: 18ch;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-width: 720px) {
  .topbar { justify-content: flex-end; gap: 8px; }
  .breadcrumbs { margin-right: auto; min-width: 0; }
  .breadcrumbs a, .breadcrumbs [aria-hidden], .topbar-user .role { display: none; }
  .topbar-actions { gap: 5px; }
  .topbar-user { gap: 4px; }
  .account-name { max-width: 8ch; }
}

@media (max-width: 390px) {
  .account-name { display: none; }
}
</style>

import { createRouter, createWebHistory } from 'vue-router'
const AdminLayout = () => import('../layouts/AdminLayout.vue')
import { watch } from 'vue'
import { ElMessage } from 'element-plus'
import { auth } from '../stores/auth.js'

export const pages = [
  { path: 'dashboard', title: '系统概览', file: 'Overview', icon: 'overview', group: '运行' },
  { path: 'training', title: '模型训练', file: 'Training', icon: 'training', group: '运行' },
  { path: 'monitor', title: '训练监控', file: 'Monitor', icon: 'monitor', group: '运行' },
  { path: 'models', title: '模型管理', file: 'Models', icon: 'models', group: '资产' },
  { path: 'recognition', title: '数字识别', file: 'Recognition', icon: 'recognition', group: '资产' },
  { path: 'users', title: '用户管理', file: 'Users', icon: 'users', group: '管理' },
  { path: 'statistics', title: '统计分析', file: 'Statistics', icon: 'stats', group: '管理' },
]

export const navGroups = ['运行', '资产', '管理'].map(label => ({
  label,
  items: pages.filter(page => page.group === label),
}))

const views = import.meta.glob('../views/*.vue')
const router = createRouter({ history: createWebHistory(), routes: [{path:'/',component:AdminLayout,meta:{requiresAuth:true},children:[{path:'',redirect:'/dashboard'},{path:'profile',meta:{title:'个人中心'},component:views['../views/Profile.vue']},...pages.map(({path,title,file})=>({path,meta:{title,adminOnly:path==='users'},component:views['../views/'+file+'.vue']}))]},{path:'/login',component:views['../views/Login.vue']},{path:'/register',component:views['../views/Register.vue']},{path:'/:pathMatch(.*)*',redirect:'/dashboard'}] })
router.beforeEach(async to => {
  if (!to.meta.requiresAuth) return true
  try {
    const user = await auth.ensureUser()
    if (!user) return { path:'/login', query:{redirect:to.fullPath} }
    if (to.meta.adminOnly && user.role !== 'ADMIN') {
      ElMessage.warning('仅管理员可访问用户管理')
      return '/dashboard'
    }
    return true
  } catch {
    ElMessage.error('无法确认登录状态，请重新登录或检查后端连接')
    return { path:'/login', query:{redirect:to.fullPath} }
  }
})
watch(auth.user, user => {
  if (!user && router.currentRoute.value.meta.requiresAuth) router.replace({path:'/login',query:{redirect:router.currentRoute.value.fullPath}})
})
window.addEventListener('storage', event => {
  if (event.key === 'hdr_token' || event.key === null) auth.reset()
})
export default router

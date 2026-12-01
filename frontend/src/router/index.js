import { createRouter, createWebHistory } from 'vue-router'
const AdminLayout = () => import('../layouts/AdminLayout.vue')
import { watch } from 'vue'
import { ElMessage } from 'element-plus'
import { auth } from '../stores/auth.js'

export const pages = [
  {
    path: 'dashboard', title: '系统概览', file: 'Overview', icon: 'overview', group: '运行',
    help: {
      desc: '系统当前状态：在用模型、服务链路、已登记实验与最近任务。',
      tips: ['指标卡可以直接跳到模型、识别或监控页面。', '指标来自本地实验文件；缺失值显示「未记录」，不补默认值。'],
    },
  },
  {
    path: 'recognition', title: '数字识别', file: 'Recognition', icon: 'recognition', group: '运行',
    help: {
      desc: '手写或上传图片，识别单个数字或一行 1–8 位数字串。',
      tips: ['支持 PNG/JPEG，≤10 MB，宽高 ≤4096。', '数字串请让数字之间留出空隙。', '每次识别都会写入个人识别历史，可在统计分析页查看。', '识别结果下方可点「正确 / 错误」做人工判定，会计入统计分析。'],
    },
  },
  {
    path: 'models', title: '模型管理', file: 'Models', icon: 'models', group: '模型',
    help: {
      desc: '查看已登记模型、权重文件与历史指标，并切换当前账号使用的识别模型。',
      tips: ['同一架构的最佳、最终与训练 checkpoint 是不同的权重文件。', '切换只影响当前账号，其他用户不受影响。'],
    },
  },
  {
    path: 'datasets', title: '数据集管理', file: 'Datasets', icon: 'dataset', group: '模型', adminOnly: true,
    help: {
      desc: '管理自定义数据集：按训练集 / 测试集查看图片，单张或批量增删。',
      tips: ['只列出管理员新建或导入的自定义数据集；内置 MNIST 与 EMNIST 不在本页管理。', '图片必须是 28×28 灰度 PNG（黑底白字），系统不缩放。', '至少 20 张、0–9 齐全、训练集覆盖十类且测试集非空才能用于训练。'],
    },
  },
  {
    path: 'training', title: '模型训练', file: 'Training', icon: 'training', group: '模型',
    help: {
      desc: '按四步配置一次真实训练，启动后自动跳转到训练监控。',
      tips: ['参数、默认值与约束来自 Python 模型服务。', '本机 CPU 单任务，一次训练可能持续数分钟。', '训练期间可在监控页取消，取消在当前批次结束后生效。'],
    },
  },
  {
    path: 'monitor', title: '训练监控', file: 'Monitor', icon: 'monitor', group: '模型',
    help: {
      desc: '选择一个训练任务，查看进度、曲线、指标、日志与配置。',
      tips: ['在线任务每 2 秒刷新；历史实验只读。', '取消不会删除已完成的轮次。'],
    },
  },
  {
    path: 'users', title: '用户管理', file: 'Users', icon: 'users', group: '用户', adminOnly: true,
    help: {
      desc: '本地 SQLite 账号列表；管理员账号受保护。',
      tips: ['只能注销普通用户，注销后同名可重新注册为全新账号。', '模型与识别历史保留，但解除账号关联。'],
    },
  },
  {
    path: 'statistics', title: '统计分析', file: 'Statistics', icon: 'stats', group: '用户',
    help: {
      desc: '按五种口径查看识别表现：识别次数、人工判定、数字分布、模型使用与识别历史。',
      tips: ['趋势包含成功与失败提交；数字分布只统计成功结果。', '「人工判定」统计结果页手动标记的正确 / 错误，未标记记为未判定。', '数字串按位计数；模型使用按成功提交次数统计。', '管理员可切换「全部用户 / 仅自己」。'],
    },
  },
]

export const navGroups = ['运行', '模型', '用户'].map(label => ({
  label,
  items: pages.filter(page => page.group === label),
}))

const profileHelp = {
  desc: '当前账号信息与密码。',
  tips: ['修改密码会让此前签发的全部会话失效，需要重新登录。'],
}

const datasetDetailHelp = {
  desc: '一个自定义数据集的训练集 / 测试集图片，可单张或批量增删。',
  tips: ['图片必须是 28×28 灰度 PNG（黑底白字），系统不缩放、不裁剪。', '至少 20 张、0–9 齐全、训练集覆盖十类且测试集非空才能用于训练。', '增删后立即重建训练用的数据包；「返回数据集列表」回到上一页。'],
}

const views = import.meta.glob('../views/*.vue')
const router = createRouter({ history: createWebHistory(), routes: [{ path: '/', component: AdminLayout, meta: { requiresAuth: true }, children: [{ path: '', redirect: '/dashboard' }, { path: 'profile', meta: { title: '个人中心', group: '用户', help: profileHelp }, component: views['../views/Profile.vue'] }, { path: 'datasets/:datasetId', meta: { title: '数据集详情', group: '模型', help: datasetDetailHelp, adminOnly: true }, component: views['../views/DatasetDetail.vue'] }, ...pages.map(({ path, title, file, group, help, adminOnly }) => ({ path, meta: { title, group, help, adminOnly: Boolean(adminOnly) }, component: views['../views/' + file + '.vue'] }))] }, { path: '/login', component: views['../views/Login.vue'] }, { path: '/register', component: views['../views/Register.vue'] }, { path: '/:pathMatch(.*)*', redirect: '/dashboard' }] })
router.beforeEach(async to => {
  if (!to.meta.requiresAuth) return true
  try {
    const user = await auth.ensureUser()
    if (!user) return { path: '/login', query: { redirect: to.fullPath } }
    if (to.meta.adminOnly && user.role !== 'ADMIN') {
      ElMessage.warning(`仅管理员可访问「${to.meta.title}」`)
      return '/dashboard'
    }
    return true
  } catch {
    ElMessage.error('无法确认登录状态，请重新登录或检查后端连接')
    return { path: '/login', query: { redirect: to.fullPath } }
  }
})
watch(auth.user, user => {
  if (!user && router.currentRoute.value.meta.requiresAuth) router.replace({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
})
window.addEventListener('storage', event => {
  if (event.key === 'hdr_token' || event.key === null) auth.reset()
})
export default router

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRoute } from 'vue-router'
import { api, cancelTrainingJob, createTrainingSnapshot, getTrainingJobs, pauseTrainingJob, resumeTrainingJob } from '../api'
import { validationStrategies } from '../utils/training-options'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import Stamp from '../components/Stamp.vue'
import SourceMark from '../components/SourceMark.vue'
import DataChart from '../components/DataChart.vue'
import AppIcon from '../components/AppIcon.vue'
import LazySelect from '../components/LazySelect.vue'
import { formatBeijingTime } from '../utils/time.js'

const route = useRoute()
const jobsRemote = useRemote(getTrainingJobs)
const tasksRemote = useRemote(api.tasks)
const selection = ref('')
const tab = ref('curves')
const cancelling = ref(false)
const pausing = ref(false)
const resuming = ref(false)
const snapshotDialog = ref(false)
const snapshotSource = ref('best')
const savingSnapshot = ref(false)
const taskDetail = ref(null)
const taskLoading = ref(false)
const taskError = ref('')
const resources = ref(null)
const resourceError = ref('')
const historyQuery = ref('')
const historyStatus = ref('')
let pollTimer
let unmounted = false

const jobs = computed(() => jobsRemote.data.value || [])
const tasks = computed(() => tasksRemote.data.value || [])
const filteredJobs = computed(() => jobs.value.filter(job => matchesHistory(job, true)))
const filteredTasks = computed(() => tasks.value.filter(task => matchesHistory(task, false)))
const hasHistoryFilters = computed(() => Boolean(historyQuery.value.trim() || historyStatus.value))
const loading = computed(() => jobsRemote.loading.value || tasksRemote.loading.value)
const error = computed(() => jobsRemote.error.value || tasksRemote.error.value)
const isJob = computed(() => selection.value.startsWith('job:'))
const selectedId = computed(() => selection.value.slice(selection.value.indexOf(':') + 1))

function matchesHistory(row, online) {
  const text = historyQuery.value.trim().toLowerCase()
  if (text) {
    const haystack = [row.name, row.id, row.ownerName, row.parameters?.datasetId, row.parameters?.modelType, row.datasetId, row.model]
      .map(value => String(value || '').toLowerCase()).join(' ')
    if (!haystack.includes(text)) return false
  }
  if (!historyStatus.value) return true
  return online && row.status === historyStatus.value
}

function clearHistoryFilters() {
  historyQuery.value = ''
  historyStatus.value = ''
}

const detail = computed(() => {
  if (!selection.value) return null
  if (isJob.value) return jobs.value.find(job => String(job.id) === selectedId.value) || null
  return taskDetail.value
})

const statusNames = { QUEUED: '排队中', RUNNING: '运行中', PAUSING: '暂停中', PAUSED: '已暂停', CANCELLING: '取消中', CANCELLED: '已取消', SUCCEEDED: '已完成', FAILED: '失败' }
const taskGroups = computed(() => [
  filteredJobs.value.length
    ? { label: '在线任务', options: filteredJobs.value.map(job => ({ value: 'job:' + job.id, label: job.name + ' · ' + (statusNames[job.status] || job.status) })) }
    : null,
  filteredTasks.value.length
    ? { label: '历史实验', options: filteredTasks.value.map(task => ({ value: 'task:' + task.id, label: task.name })) }
    : null,
].filter(Boolean))
const activeStatuses = ['QUEUED', 'RUNNING', 'CANCELLING', 'PAUSING']
const statusText = computed(() => {
  if (!detail.value) return ''
  if (isJob.value) return statusNames[detail.value.status] || detail.value.status
  return '历史记录'
})
const stampState = computed(() => {
  if (!detail.value) return 'idle'
  if (!isJob.value) return 'done'
  return ({ RUNNING: 'running', PAUSING: 'queued', PAUSED: 'queued', SUCCEEDED: 'done', FAILED: 'failed', CANCELLED: 'cancelled', QUEUED: 'queued' })[detail.value.status] || 'idle'
})
const isActive = computed(() => isJob.value && activeStatuses.includes(detail.value?.status))
const isPaused = computed(() => isJob.value && detail.value?.status === 'PAUSED')
const canOperate = computed(() => isJob.value && (isActive.value || isPaused.value))
const validationStrategy = computed(() => detail.value?.parameters?.validationStrategy || detail.value?.config?.data?.validation_strategy)
const isCrossValidation = computed(() => validationStrategy.value === 'cross_validation_5')
const canSnapshot = computed(() => isJob.value && !isCrossValidation.value && ['RUNNING', 'PAUSING', 'PAUSED'].includes(detail.value?.status))

const totalEpochs = computed(() => {
  if (!detail.value) return 0
  return detail.value.parameters?.epochs ?? detail.value.configuredEpochs ?? detail.value.epochCount ?? 0
})
const doneEpochs = computed(() => detail.value?.epochCount ?? 0)
const stripCells = computed(() => {
  const total = totalEpochs.value
  if (!total) return []
  const limit = Math.min(total, 60)
  const done = total <= 60 ? doneEpochs.value : Math.round((doneEpochs.value / total) * limit)
  return Array.from({ length: limit }, (_, index) => {
    if (index < done) return 'done'
    if (index === done && isPaused.value) return 'paused'
    if (index === done && isActive.value) return 'current'
    return ''
  })
})
const acc = value => (value === null || value === undefined ? '未记录' : Number(value).toFixed(2) + '%')
const display = value => (value === null || value === undefined || value === '' ? '未记录' : value)
const etaText = computed(() => {
  if (!isJob.value) return '—'
  if (isPaused.value) return '已暂停'
  if (detail.value?.status !== 'RUNNING') return '—'
  const seconds = detail.value?.etaSeconds
  if (seconds === null || seconds === undefined) return '计算中'
  if (seconds <= 0) return '即将完成'
  const minutes = Math.floor(seconds / 60)
  const rest = Math.round(seconds % 60)
  return minutes ? `${minutes} 分 ${rest} 秒` : `${rest} 秒`
})
const percent = value => (value === null || value === undefined ? '不可用' : (Number(value) * 100).toFixed(1) + '%')
const memoryText = computed(() => {
  if (resources.value?.memoryUsage == null) return '不可用'
  return percent(resources.value.memoryUsage)
})
const cpuText = computed(() => percent(resources.value?.cpuUsage))

const metrics = computed(() => detail.value?.metrics || [])
const datasetId = computed(() => detail.value?.parameters?.datasetId || detail.value?.datasetId ||
  detail.value?.parameters?.dataset || detail.value?.dataset)
const evaluationSplit = computed(() => {
  if (isCrossValidation.value) return 'CV Validation'
  return datasetId.value?.startsWith('custom_') ? 'Validation' : 'Test'
})
const labels = computed(() => metrics.value.map(row => String(row.epoch)))
const losses = computed(() => [
  { name: 'Train Loss', data: metrics.value.map(row => row.trainLoss) },
  { name: evaluationSplit.value + ' Loss', data: metrics.value.map(row => row.testLoss) },
])
const accuracies = computed(() => [
  { name: 'Train Accuracy', data: metrics.value.map(row => row.trainAccuracy) },
  { name: evaluationSplit.value + ' Accuracy', data: metrics.value.map(row => row.testAccuracy) },
])
const logs = computed(() => detail.value?.logs || [])
const config = computed(() => detail.value?.config || null)

async function loadTask(id) {
  taskLoading.value = true
  taskError.value = ''
  taskDetail.value = null
  try {
    const value = await api.task(id)
    if (!unmounted && selection.value === 'task:' + id) taskDetail.value = value
  } catch (err) {
    if (!unmounted) taskError.value = err.message
  } finally {
    if (!unmounted) taskLoading.value = false
  }
}

function select(value) {
  selection.value = value
  tab.value = 'curves'
  if (value.startsWith('task:')) loadTask(value.slice(5))
}

function defaultSelection() {
  if (jobs.value.length) return 'job:' + jobs.value[0].id
  if (tasks.value.length) return 'task:' + tasks.value[0].id
  return ''
}

watch([jobs, tasks], ([nextJobs, nextTasks]) => {
  if (!selection.value && (nextJobs.length || nextTasks.length)) select(defaultSelection())
  if (selection.value.startsWith('task:')) {
    const id = selection.value.slice(5)
    if (!nextTasks.some(task => String(task.id) === id)) select(defaultSelection())
  }
  if (selection.value.startsWith('job:') && jobsRemote.data.value &&
      !nextJobs.some(job => 'job:' + job.id === selection.value)) {
    select(defaultSelection())
  }
})

watch(() => route.query.job, value => {
  if (typeof value === 'string' && value) select('job:' + value)
})

async function loadResources() {
  try {
    resources.value = await api.resources()
    resourceError.value = ''
  } catch (err) {
    resourceError.value = err.message
  }
}

async function poll() {
  await Promise.all([jobsRemote.reload(), loadResources()])
  if (unmounted) return
  if (isActive.value) pollTimer = setTimeout(poll, 2000)
  else pollTimer = undefined
}

function schedulePoll() {
  clearTimeout(pollTimer)
  pollTimer = undefined
  if (isActive.value) pollTimer = setTimeout(poll, 2000)
}

watch(isActive, schedulePoll)

async function refresh() {
  clearTimeout(pollTimer)
  await Promise.all([jobsRemote.reload(), tasksRemote.reload(), loadResources()])
  if (selection.value.startsWith('task:')) await loadTask(selectedId.value)
  schedulePoll()
}

async function cancel() {
  if (cancelling.value || !detail.value) return
  try {
    await ElMessageBox.confirm(
      isPaused.value
        ? '取消后这次训练会结束，已完成的轮次保留，但不能再恢复。确定取消？'
        : '取消在当前批次结束后生效，已完成的轮次会保留。确定取消这次训练？',
      isPaused.value ? '取消已暂停的训练' : '取消训练',
      { confirmButtonText: '确认取消', cancelButtonText: '继续训练', type: 'warning', confirmButtonClass: 'el-button--danger' },
    )
  } catch { return }
  cancelling.value = true
  try {
    await cancelTrainingJob(detail.value.id)
    ElMessage.info(isPaused.value ? '训练已取消' : '已请求取消，等待当前批次结束')
    await jobsRemote.reload()
    schedulePoll()
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    cancelling.value = false
  }
}

async function pause() {
  if (pausing.value || !detail.value) return
  pausing.value = true
  try {
    await pauseTrainingJob(detail.value.id)
    ElMessage.info('已请求暂停，当前批次结束后立即停止')
    await jobsRemote.reload()
    schedulePoll()
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    pausing.value = false
  }
}

async function resume() {
  if (resuming.value || !detail.value) return
  resuming.value = true
  try {
    await resumeTrainingJob(detail.value.id)
    ElMessage.success('已从断点恢复训练')
    await jobsRemote.reload()
    schedulePoll()
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    resuming.value = false
  }
}

function openSnapshot() {
  snapshotSource.value = detail.value?.bestEpoch ? 'best' : 'current'
  snapshotDialog.value = true
}

async function saveSnapshot() {
  if (savingSnapshot.value || !detail.value) return
  savingSnapshot.value = true
  try {
    await createTrainingSnapshot(detail.value.id, snapshotSource.value)
    ElMessage.success('权重快照已存储，可在模型管理查看')
    snapshotDialog.value = false
    await jobsRemote.reload()
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    savingSnapshot.value = false
  }
}

function downloadLogs() {
  if (!detail.value || !logs.value.length) return
  const blob = new Blob([logs.value.join('\n') + '\n'], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `training-${detail.value.id}.log`
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

onMounted(() => {
  loadResources()
  if (typeof route.query.job === 'string' && route.query.job) selection.value = 'job:' + route.query.job
})

onBeforeUnmount(() => {
  unmounted = true
  clearTimeout(pollTimer)
})
</script>

<template>
  <div class="page-body">
    <div class="page-toolbar">
      <span class="toolbar-note">在线任务每 2 秒刷新；历史实验只读</span>
      <el-input v-model="historyQuery" clearable placeholder="搜索任务 / 数据集" aria-label="搜索训练历史" style="width: 190px" />
      <el-select v-model="historyStatus" clearable placeholder="全部状态" aria-label="按训练状态筛选" style="width: 130px">
        <el-option label="运行中" value="RUNNING" />
        <el-option label="已暂停" value="PAUSED" />
        <el-option label="已完成" value="SUCCEEDED" />
        <el-option label="失败" value="FAILED" />
        <el-option label="已取消" value="CANCELLED" />
      </el-select>
      <el-button v-if="hasHistoryFilters" link @click="clearHistoryFilters">清除筛选</el-button>
      <LazySelect
        :model-value="selection"
        class="task-select"
        placeholder="选择任务"
        :disabled="!jobs.length && !tasks.length"
        :groups="taskGroups"
        @update:model-value="select"
      />
      <el-button :loading="loading" @click="refresh">
        <AppIcon name="refresh" :size="15" />
      </el-button>
    </div>
    <RemoteState
      :loading="loading && !detail"
      :error="error"
      :empty="!loading && !error && !jobs.length && !tasks.length"
      empty-title="还没有任何训练任务"
      empty-text="先到模型训练页配置一次，提交后会立刻出现在这里。"
      @retry="refresh"
    >
      <template v-if="!jobs.length && !tasks.length" #empty>
        <RouterLink to="/training">去配置训练 →</RouterLink>
      </template>

      <div v-if="detail || taskLoading || taskError" class="stack">
        <RemoteState v-if="taskError" :error="taskError" @retry="loadTask(selectedId)" />

        <section v-if="detail" class="record">
          <div class="record-head">
            <div class="grow">
              <h2 class="record-title">{{ detail.name }}</h2>
              <p class="record-sub mono">
                {{ isJob ? '任务 ' + detail.id : '实验 ' + (detail.id || '—') }}
                <template v-if="isJob && detail.ownerName"> · 提交者 {{ detail.ownerName }}</template>
                <template v-if="isJob && detail.updatedAt"> · 更新 {{ formatBeijingTime(detail.updatedAt) }}</template>
              </p>
            </div>
            <div class="record-tools">
              <Stamp :state="stampState" :text="statusText" />
              <template v-if="isJob">
                <template v-if="!isCrossValidation">
                  <el-button v-if="detail.status === 'RUNNING'" size="small" :loading="pausing" @click="pause">暂停训练</el-button>
                  <el-button v-else-if="detail.status === 'PAUSING'" size="small" disabled>暂停中…</el-button>
                  <el-button v-else-if="detail.status === 'PAUSED'" size="small" type="primary" :loading="resuming" @click="resume">恢复训练</el-button>
                </template>
                <el-button v-if="canSnapshot && detail.epochCount" size="small" @click="openSnapshot">存权重</el-button>
                <el-button v-if="canOperate" size="small" :loading="cancelling" @click="cancel">取消训练</el-button>
              </template>
            </div>
          </div>

          <div class="record-body">
            <dl class="fields">
              <div>
                <dt>数据集 / 模型</dt>
                <dd>
                  {{ datasetId || '未记录' }}
                  <span class="muted"> · </span>
                  {{ detail.parameters?.modelType || detail.parameters?.model || detail.model || '未记录' }}
                </dd>
              </div>
              <div v-if="validationStrategies[validationStrategy]">
                <dt>验证策略</dt>
                <dd>{{ validationStrategies[validationStrategy] }}</dd>
              </div>
              <div>
                <dt>已记录 / 配置 Epoch</dt>
                <dd class="mono">{{ doneEpochs }} / {{ totalEpochs || '—' }}</dd>
              </div>
              <div v-if="isJob">
                <dt>预计剩余</dt>
                <dd class="mono">{{ etaText }}</dd>
              </div>
              <div v-if="isJob">
                <dt>服务器资源</dt>
                <dd class="mono">CPU {{ cpuText }} · 内存 {{ memoryText }}</dd>
              </div>
              <div>
                <dt>最佳 {{ evaluationSplit }} Accuracy</dt>
                <dd class="mono">{{ acc(detail.bestAccuracy) }} <span class="muted">· E{{ display(detail.bestEpoch) }}</span></dd>
              </div>
              <div>
                <dt>{{ isJob ? 'Batch / 初始 LR' : 'Batch / 初始 LR' }}</dt>
                <dd class="mono">{{ display(detail.parameters?.batchSize) }} / {{ display(detail.parameters?.learningRate) }}</dd>
              </div>
              <div v-if="isJob">
                <dt>开始 / 结束</dt>
                <dd class="mono">{{ formatBeijingTime(detail.startedAt) }} → {{ formatBeijingTime(detail.finishedAt) }}</dd>
              </div>
              <div v-if="isJob">
                <dt>训练起点</dt>
                <dd>{{ detail.baseModel?.name
                  ? '基于 ' + detail.baseModel.name + (detail.baseModel.datasetId ? '（' + detail.baseModel.datasetId + '）' : '') + ' 微调'
                  : '从零开始' }}</dd>
              </div>
              <div v-if="isJob && detail.pausedAt">
                <dt>暂停于</dt>
                <dd class="mono">{{ formatBeijingTime(detail.pausedAt) }}</dd>
              </div>
            </dl>
            <p v-if="resourceError" class="muted" role="alert">资源监控不可用：{{ resourceError }}</p>

            <div v-if="stripCells.length" class="epoch-strip" :title="`已完成 ${doneEpochs} / ${totalEpochs} 轮`">
              <i v-for="(state, index) in stripCells" :key="index" :class="state" />
            </div>
            <div v-if="stripCells.length" class="epoch-legend">
              <span>Epoch 格带 <b>{{ doneEpochs }} / {{ totalEpochs }}</b></span>
              <span v-if="detail.status === 'PAUSING'">暂停中 · 当前批次结束后停止</span>
              <span v-else-if="isPaused">已暂停 · 恢复后从第 {{ doneEpochs + 1 }} 轮继续</span>
              <span v-else-if="isActive">运行中 · {{ detail.progress ?? 0 }}%</span>
              <span v-else>{{ isJob ? '任务结束于 ' + formatBeijingTime(detail.finishedAt) : '历史实验只读' }}</span>
            </div>

            <div v-if="detail.snapshots?.length" class="snapshots">
              <span class="snapshots-label">权重快照</span>
              <span v-for="snap in detail.snapshots" :key="snap.id" class="snapshots-item" :title="snap.file + ' · ' + formatBeijingTime(snap.createdAt)">
                <span class="mono">E{{ snap.epoch }}</span>
                <span>{{ snap.source === 'best' ? '最佳' : '当前' }}</span>
                <span v-if="snap.accuracy != null" class="muted mono">{{ snap.accuracy.toFixed(2) }}%</span>
              </span>
            </div>

            <div v-if="detail.error && detail.status === 'FAILED'" class="notice" style="margin-top: 14px">
              <span class="notice-mark" />
              <div><b>任务失败</b><p class="muted" style="margin-top: 2px">{{ detail.error }}</p></div>
            </div>
          </div>
        </section>

        <div v-if="detail" class="tabs" role="tablist" aria-label="任务详情">
          <button v-for="item in [['curves','曲线'],['metrics','指标'],['logs','日志'],['config','配置']]" :key="item[0]"
            class="tab" role="tab" :aria-selected="tab === item[0]" @click="tab = item[0]">{{ item[1] }}</button>
        </div>

        <template v-if="detail">
          <div v-if="tab === 'curves'" class="tab-view">
            <div v-if="metrics.length" class="split">
              <DataChart title="Loss 曲线" :labels="labels" :series="losses" :height="210" :source-label="isJob ? '真实训练指标' : '真实 history.json'" />
              <DataChart title="Accuracy 曲线（%）" percentage :labels="labels" :series="accuracies" :height="210" :source-label="isJob ? '真实训练指标' : '真实 history.json'" />
            </div>
            <section v-else class="panel">
              <div class="empty">
                <b>还没有可绘制的指标</b>
                <p>{{ isActive ? '首轮训练完成后才会产生曲线，页面会自动刷新。' : '该实验没有记录逐轮指标。' }}</p>
              </div>
            </section>
          </div>

          <section v-else-if="tab === 'metrics'" class="panel">
            <div class="panel-head">
              <h2 class="panel-title">逐轮指标</h2>
              <span class="panel-meta"><SourceMark kind="real" text="真实记录" /></span>
            </div>
            <div v-if="metrics.length" class="table-frame" style="max-height: 320px; overflow-y: auto">
              <table class="grid">
                <thead>
                  <tr><th>Epoch</th><th>Train Loss</th><th>{{ evaluationSplit }} Loss</th><th>Train Acc</th><th>{{ evaluationSplit }} Acc</th><th>LR</th></tr>
                </thead>
                <tbody>
                  <tr v-for="row in metrics" :key="row.epoch">
                    <td class="mono">{{ row.epoch }}</td>
                    <td class="mono">{{ display(row.trainLoss) }}</td>
                    <td class="mono">{{ display(row.testLoss) }}</td>
                    <td class="mono">{{ display(row.trainAccuracy) }}</td>
                    <td class="mono">{{ display(row.testAccuracy) }}</td>
                    <td class="mono">{{ display(row.learningRate) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div v-else class="empty"><b>没有逐轮指标</b><p>该任务尚未记录任何 Epoch。</p></div>
          </section>

          <section v-else-if="tab === 'logs'" class="panel">
            <div class="panel-head">
              <h2 class="panel-title">训练日志</h2>
              <span class="panel-meta">
                {{ logs.length }} 行
                <el-button link :disabled="!logs.length" @click="downloadLogs">下载日志</el-button>
              </span>
            </div>
            <template v-if="logs.length"><pre class="log">{{ logs.join('\n') }}</pre></template>
            <div v-else class="empty"><b>没有可展示的日志</b><p>历史实验不保存训练日志；在线任务会显示最近 200 条。</p></div>
          </section>

          <section v-else class="panel">
            <div class="panel-head">
              <h2 class="panel-title">完整训练配置</h2>
              <span class="panel-meta">config.yaml 原文</span>
            </div>
            <pre v-if="config">{{ JSON.stringify(config, null, 2) }}</pre>
            <div v-else class="empty"><b>配置未记录</b><p>该任务没有可读取的配置快照。</p></div>
          </section>
        </template>

        <div v-else-if="taskLoading" class="loading-line" />
      </div>
    </RemoteState>

    <el-dialog v-model="snapshotDialog" title="存储当前权重" width="440px" append-to-body>
      <p class="muted" style="margin-bottom: 14px">
        不需要暂停训练。快照写入本次实验目录，训练照常继续，并会出现在模型页的权重文件里。
      </p>
      <el-radio-group v-model="snapshotSource" class="snapshot-options">
        <el-radio value="best" :disabled="!detail?.bestEpoch">
          当前最佳 · E{{ display(detail?.bestEpoch) }} · {{ acc(detail?.bestAccuracy) }}
        </el-radio>
        <el-radio value="current">当前权重 · 最近第 {{ display(detail?.epochCount) }} 轮</el-radio>
      </el-radio-group>
      <template #footer>
        <el-button @click="snapshotDialog = false">取消</el-button>
        <el-button type="primary" :loading="savingSnapshot" @click="saveSnapshot">存储</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.task-select {
  width: 300px;
}

.tab-view > .split {
  margin: 0;
}

.snapshot-options {
  display: grid;
  gap: 10px;
}

@media (max-width: 720px) {
  .task-select {
    flex: 1;
    width: auto;
    min-width: 0;
  }
}
</style>

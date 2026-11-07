<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRoute } from 'vue-router'
import { api, cancelTrainingJob, getTrainingJobs } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import Stamp from '../components/Stamp.vue'
import SourceMark from '../components/SourceMark.vue'
import DataChart from '../components/DataChart.vue'
import AppIcon from '../components/AppIcon.vue'

const route = useRoute()
const jobsRemote = useRemote(getTrainingJobs)
const tasksRemote = useRemote(api.tasks)
const selection = ref('')
const tab = ref('curves')
const cancelling = ref(false)
const taskDetail = ref(null)
const taskLoading = ref(false)
const taskError = ref('')
let pollTimer
let unmounted = false

const jobs = computed(() => jobsRemote.data.value || [])
const tasks = computed(() => tasksRemote.data.value || [])
const loading = computed(() => jobsRemote.loading.value || tasksRemote.loading.value)
const error = computed(() => jobsRemote.error.value || tasksRemote.error.value)
const isJob = computed(() => selection.value.startsWith('job:'))
const selectedId = computed(() => selection.value.slice(selection.value.indexOf(':') + 1))

const detail = computed(() => {
  if (!selection.value) return null
  if (isJob.value) return jobs.value.find(job => String(job.id) === selectedId.value) || null
  return taskDetail.value
})

const statusNames = { QUEUED: '排队中', RUNNING: '运行中', CANCELLING: '取消中', CANCELLED: '已取消', SUCCEEDED: '已完成', FAILED: '失败' }
const activeStatuses = ['QUEUED', 'RUNNING', 'CANCELLING']
const statusText = computed(() => {
  if (!detail.value) return ''
  if (isJob.value) return statusNames[detail.value.status] || detail.value.status
  return '历史记录'
})
const stampState = computed(() => {
  if (!detail.value) return 'idle'
  if (!isJob.value) return 'done'
  return ({ RUNNING: 'running', SUCCEEDED: 'done', FAILED: 'failed', CANCELLED: 'cancelled', QUEUED: 'queued' })[detail.value.status] || 'idle'
})
const isActive = computed(() => isJob.value && activeStatuses.includes(detail.value?.status))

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
    if (index === done && isActive.value) return 'current'
    return ''
  })
})
const acc = value => (value === null || value === undefined ? '未记录' : Number(value).toFixed(2) + '%')
const display = value => (value === null || value === undefined || value === '' ? '未记录' : value)

const metrics = computed(() => detail.value?.metrics || [])
const labels = computed(() => metrics.value.map(row => String(row.epoch)))
const losses = computed(() => [
  { name: 'Train Loss', data: metrics.value.map(row => row.trainLoss) },
  { name: 'Test Loss', data: metrics.value.map(row => row.testLoss) },
])
const accuracies = computed(() => [
  { name: 'Train Accuracy', data: metrics.value.map(row => row.trainAccuracy) },
  { name: 'Test Accuracy', data: metrics.value.map(row => row.testAccuracy) },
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
  if (selection.value.startsWith('job:') && !nextJobs.some(job => 'job:' + job.id === selection.value)) {
    select(defaultSelection())
  }
})

watch(() => route.query.job, value => {
  if (typeof value === 'string' && value) select('job:' + value)
})

async function poll() {
  await jobsRemote.reload()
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
  await Promise.all([jobsRemote.reload(), tasksRemote.reload()])
  if (selection.value.startsWith('task:')) await loadTask(selectedId.value)
  schedulePoll()
}

async function cancel() {
  if (cancelling.value || !detail.value) return
  try {
    await ElMessageBox.confirm('取消在当前批次结束后生效，已完成的轮次会保留。确定取消这次训练？', '取消训练', {
      confirmButtonText: '确认取消', cancelButtonText: '继续训练', type: 'warning', confirmButtonClass: 'el-button--danger',
    })
  } catch { return }
  cancelling.value = true
  try {
    await cancelTrainingJob(detail.value.id)
    ElMessage.info('已请求取消，等待当前批次结束')
    await jobsRemote.reload()
    schedulePoll()
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    cancelling.value = false
  }
}

onMounted(() => {
  if (typeof route.query.job === 'string' && route.query.job) selection.value = 'job:' + route.query.job
})

onBeforeUnmount(() => {
  unmounted = true
  clearTimeout(pollTimer)
})
</script>

<template>
  <PageHeader title="训练监控" desc="选择一个任务查看真实训练进度；在线任务每 2 秒刷新一次，历史实验只读。">
    <template #actions>
      <el-select
        :model-value="selection"
        class="task-select"
        placeholder="选择任务"
        filterable
        :disabled="!jobs.length && !tasks.length"
        @update:model-value="select"
      >
        <el-option-group v-if="jobs.length" label="在线任务">
          <el-option v-for="job in jobs" :key="'job:' + job.id" :value="'job:' + job.id" :label="job.name + ' · ' + (statusNames[job.status] || job.status)" />
        </el-option-group>
        <el-option-group v-if="tasks.length" label="历史实验">
          <el-option v-for="task in tasks" :key="'task:' + task.id" :value="'task:' + task.id" :label="task.name" />
        </el-option-group>
      </el-select>
      <el-button :loading="loading" @click="refresh">
        <AppIcon name="refresh" :size="15" />
      </el-button>
    </template>
  </PageHeader>

  <div class="page-body">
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
          <span class="record-tab">{{ isJob ? 'Online run' : 'Experiment record' }}</span>
          <div class="record-head">
            <div class="grow">
              <h2 class="record-title">{{ detail.name }}</h2>
              <p class="record-sub mono">
                {{ isJob ? '任务 ' + detail.id : '实验 ' + (detail.id || '—') }}
                <template v-if="isJob && detail.ownerName"> · 提交者 {{ detail.ownerName }}</template>
                <template v-if="isJob && detail.updatedAt"> · 更新 {{ detail.updatedAt }}</template>
              </p>
            </div>
            <div class="record-tools">
              <Stamp :state="stampState" :text="statusText" />
              <el-button v-if="isActive" size="small" :loading="cancelling" @click="cancel">取消训练</el-button>
            </div>
          </div>

          <div class="record-body">
            <dl class="fields">
              <div>
                <dt>数据集 / 模型</dt>
                <dd>
                  {{ detail.parameters?.datasetId || detail.parameters?.dataset || detail.dataset || '未记录' }}
                  <span class="muted"> · </span>
                  {{ detail.parameters?.modelType || detail.parameters?.model || detail.model || '未记录' }}
                </dd>
              </div>
              <div>
                <dt>已记录 / 配置 Epoch</dt>
                <dd class="mono">{{ doneEpochs }} / {{ totalEpochs || '—' }}</dd>
              </div>
              <div>
                <dt>最佳 Test Accuracy</dt>
                <dd class="mono">{{ acc(detail.bestAccuracy) }} <span class="muted">· E{{ display(detail.bestEpoch) }}</span></dd>
              </div>
              <div>
                <dt>{{ isJob ? 'Batch / 初始 LR' : 'Batch / 初始 LR' }}</dt>
                <dd class="mono">{{ display(detail.parameters?.batchSize) }} / {{ display(detail.parameters?.learningRate) }}</dd>
              </div>
              <div v-if="isJob">
                <dt>开始 / 结束</dt>
                <dd class="mono">{{ display(detail.startedAt) }} → {{ display(detail.finishedAt) }}</dd>
              </div>
            </dl>

            <div v-if="stripCells.length" class="epoch-strip" :title="`已完成 ${doneEpochs} / ${totalEpochs} 轮`">
              <i v-for="(state, index) in stripCells" :key="index" :class="state" />
            </div>
            <div v-if="stripCells.length" class="epoch-legend">
              <span>Epoch 格带 <b>{{ doneEpochs }} / {{ totalEpochs }}</b></span>
              <span v-if="isActive">运行中 · {{ detail.progress ?? 0 }}%</span>
              <span v-else>{{ isJob ? '任务结束于 ' + display(detail.finishedAt) : '历史实验只读' }}</span>
            </div>

            <div v-if="detail.error" class="notice" style="margin-top: 14px">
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
                  <tr><th>Epoch</th><th>Train Loss</th><th>Test Loss</th><th>Train Acc</th><th>Test Acc</th><th>LR</th></tr>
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
              <span class="panel-meta">{{ logs.length }} 行</span>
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
  </div>
</template>

<style scoped>
.task-select {
  width: 300px;
}

.tab-view > .split {
  margin: 0;
}

@media (max-width: 720px) {
  .task-select {
    flex: 1;
    width: auto;
    min-width: 0;
  }
}
</style>

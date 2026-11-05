<script setup>
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getTrainingJobs, cancelTrainingJob } from '../api/index.js'
import DataChart from './DataChart.vue'

const route = useRoute()
const rows = ref([]), selectedId = ref(typeof route.query.job === 'string' ? route.query.job : ''), error = ref(''), loading = ref(true), cancelling = ref(false)
let timer, mounted = true, inFlight = false
const active = status => ['QUEUED','RUNNING','CANCELLING'].includes(status)
const statusNames = {QUEUED:'等待执行',RUNNING:'训练中',CANCELLING:'正在取消',CANCELLED:'已取消',SUCCEEDED:'训练完成',FAILED:'训练失败'}
const selected = computed(() => rows.value.find(row => row.id === selectedId.value))
const labels = computed(() => (selected.value?.metrics || []).map(row => String(row.epoch)))
const series = (train, test) => [
  {name:'Train', data:(selected.value?.metrics || []).map(row => row[train])},
  {name:'Test', data:(selected.value?.metrics || []).map(row => row[test])},
]
const losses = computed(() => series('trainLoss','testLoss'))
const accuracies = computed(() => series('trainAccuracy','testAccuracy'))
async function reload() {
  if (inFlight) return
  inFlight = true
  try {
    const data = await getTrainingJobs()
    if (!mounted) return
    rows.value = data
    if (!selectedId.value || !data.some(row => row.id === selectedId.value)) selectedId.value = data[0]?.id || ''
    error.value = ''
  } catch (e) { if (mounted) error.value = e.message }
  finally { inFlight = false; if (mounted) loading.value = false }
}
async function poll() {
  await reload()
  if (mounted) timer = setTimeout(poll, 2000)
}
async function cancel() {
  if (cancelling.value) return
  cancelling.value = true
  try {
    await cancelTrainingJob(selectedId.value)
    if (mounted) { ElMessage.info('已请求取消，等待当前批次结束'); await reload() }
  } catch (e) { if (mounted) ElMessage.error(e.message) }
  finally { cancelling.value = false }
}
onMounted(poll)
onBeforeUnmount(() => { mounted = false; clearTimeout(timer) })
</script>

<template>
  <section class="panel" v-loading="loading">
    <div class="panel-head"><h3>在线训练任务</h3><el-tag>真实训练 · 每 2 秒刷新</el-tag></div>
    <p class="muted">普通用户查看自己的任务，管理员查看全部任务。进度按完整 Epoch 计算，首轮完成前不会产生曲线。新模型不会自动替换当前识别模型。</p>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <el-button v-if="error" @click="reload">重新加载任务</el-button>
    <el-empty v-else-if="!loading && !rows.length" description="暂无在线任务，请先到模型训练页提交" />
    <el-table v-else :data="rows" @row-click="row => selectedId = row.id" highlight-current-row row-key="id">
      <el-table-column prop="name" label="实验名称" min-width="160" />
      <el-table-column prop="ownerName" label="提交者" />
      <el-table-column label="状态"><template #default="{row}">{{ statusNames[row.status] || row.status }}</template></el-table-column>
      <el-table-column label="完成轮次"><template #default="{row}">{{ row.epochCount }} / {{ row.parameters.epochs }}</template></el-table-column>
      <el-table-column label="进度" min-width="130"><template #default="{row}"><el-progress :percentage="row.progress" /></template></el-table-column>
      <el-table-column label="操作"><template #default="{row}"><el-button link type="primary" @click="selectedId = row.id">查看任务</el-button></template></el-table-column>
    </el-table>
  </section>
  <template v-if="selected">
    <section class="panel">
      <div class="panel-head"><h3>{{ selected.name }} · {{ statusNames[selected.status] }}</h3><el-button v-if="active(selected.status)" type="danger" :disabled="selected.status === 'CANCELLING'" :loading="cancelling" @click="cancel">取消训练</el-button></div>
      <p class="muted">任务 ID：{{ selected.id }} · 最近更新：{{ selected.updatedAt }}</p>
      <el-alert v-if="selected.error" :title="selected.error" type="error" :closable="false" />
      <el-descriptions :column="3" border>
        <el-descriptions-item label="数据集 / 模型">{{ selected.parameters.datasetId }} / {{ selected.parameters.modelType }}</el-descriptions-item>
        <el-descriptions-item label="Batch / 初始 LR">{{ selected.parameters.batchSize }} / {{ selected.parameters.learningRate }}</el-descriptions-item>
        <el-descriptions-item label="最佳 Test Accuracy">{{ selected.bestAccuracy == null ? '尚无指标' : selected.bestAccuracy.toFixed(2) + '%' }} · Epoch {{ selected.bestEpoch ?? '—' }}</el-descriptions-item>
      </el-descriptions>
      <el-collapse><el-collapse-item title="本次完整训练配置"><pre>{{ JSON.stringify(selected.config,null,2) }}</pre></el-collapse-item></el-collapse>
    </section>
    <div class="two-columns" v-if="selected.metrics.length">
      <DataChart title="在线 Loss" source-label="真实训练 Epoch 指标" :labels="labels" :series="losses" />
      <DataChart percentage title="在线 Accuracy（%）" source-label="真实训练 Epoch 指标" :labels="labels" :series="accuracies" />
    </div>
    <section class="panel"><h3>任务日志（最近 200 条）</h3><pre class="job-log">{{ selected.logs.join('\n') }}</pre></section>
  </template>
</template>

<style scoped>
.job-log { max-height: 260px; overflow: auto; white-space: pre-wrap; }
</style>

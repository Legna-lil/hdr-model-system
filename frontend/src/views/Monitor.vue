<script setup>
import { computed, ref, watch } from 'vue'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import DataChart from '../components/DataChart.vue'
import TrainingJobs from '../components/TrainingJobs.vue'

const { data, loading, error, reload } = useRemote(api.tasks)
const selected = ref(null), selectedId = ref(null), detailError = ref(''), detailLoading = ref(false)
let request = 0
async function select(id) {
  const current = ++request
  selectedId.value = id
  selected.value = null
  detailError.value = ''
  detailLoading.value = true
  try {
    const detail = await api.task(id)
    if (current === request) selected.value = detail
  } catch (e) {
    if (current === request) detailError.value = e.message
  } finally {
    if (current === request) detailLoading.value = false
  }
}
watch(data, rows => {
  request++
  selected.value = null
  detailError.value = ''
  if (rows?.length) select(rows[0].id)
})
async function refresh() {
  request++
  selected.value = null
  detailLoading.value = false
  detailError.value = ''
  await reload()
}
const labels = computed(() => (selected.value?.metrics || []).map(row => String(row.epoch)))
const losses = computed(() => [
  { name: 'Train Loss', data: (selected.value?.metrics || []).map(row => row.trainLoss) },
  { name: 'Test Loss', data: (selected.value?.metrics || []).map(row => row.testLoss) },
])
const accuracies = computed(() => [
  { name: 'Train Accuracy (%)', data: (selected.value?.metrics || []).map(row => row.trainAccuracy) },
  { name: 'Test Accuracy (%)', data: (selected.value?.metrics || []).map(row => row.testAccuracy) },
])
const display = value => value === null || value === undefined ? '未记录' : value
</script>

<template>
  <TrainingJobs />
  <RemoteState :loading="loading" :error="error" :empty="data?.length === 0" @retry="refresh">
    <section class="panel">
      <div class="panel-head"><h3>历史实验记录</h3><el-tag>真实实验文件 · 只读</el-tag></div>
      <p class="muted">展示已保存的训练历史，不代表存在正在运行的训练任务。缺失指标保持空值。</p>
      <el-table :data="data || []">
        <el-table-column prop="name" label="实验名称" min-width="140" />
        <el-table-column prop="model" label="模型结构" />
        <el-table-column prop="dataset" label="数据集" />
        <el-table-column prop="epochCount" label="已记录 Epoch" />
        <el-table-column prop="status" label="记录类型" min-width="140" />
        <el-table-column label="最佳 Test Accuracy" min-width="160"><template #default="{row}">{{ row.bestAccuracy == null ? '未记录' : row.bestAccuracy.toFixed(2) + '%' }}</template></el-table-column>
        <el-table-column label="操作" width="110"><template #default="{row}"><el-button link type="primary" @click="select(row.id)">查看历史</el-button></template></el-table-column>
      </el-table>
    </section>
  </RemoteState>
  <RemoteState v-if="!error && data?.length" :loading="detailLoading" :error="detailError" @retry="select(selectedId)">
    <template v-if="selected">
      <section class="panel">
        <div class="panel-head"><h3>{{ selected.name }}</h3><el-tag type="success">历史实验记录</el-tag></div>
        <el-descriptions :column="3" border>
          <el-descriptions-item label="模型结构">{{ display(selected.parameters?.model) }}</el-descriptions-item>
          <el-descriptions-item label="数据集">{{ display(selected.parameters?.dataset) }}</el-descriptions-item>
          <el-descriptions-item label="已记录 / 配置 Epoch">{{ selected.epochCount }} / {{ display(selected.configuredEpochs) }}</el-descriptions-item>
          <el-descriptions-item label="Batch Size">{{ display(selected.parameters?.batchSize) }}</el-descriptions-item>
          <el-descriptions-item label="初始 Learning Rate">{{ display(selected.parameters?.learningRate) }}</el-descriptions-item>
          <el-descriptions-item label="历史最佳 Test Accuracy">{{ selected.bestAccuracy == null ? '未记录' : selected.bestAccuracy.toFixed(2) + '%' }} · Epoch {{ display(selected.bestEpoch) }}</el-descriptions-item>
        </el-descriptions>
      </section>
      <div class="two-columns">
        <DataChart title="完整 Loss 曲线" source-label="真实 history.json" :labels="labels" :series="losses" />
        <DataChart percentage title="完整 Accuracy 曲线（0–100%）" source-label="真实 history.json" :labels="labels" :series="accuracies" />
      </div>
      <section class="panel">
        <h3>完整 Epoch 指标</h3>
        <el-table :data="selected.metrics || []" max-height="340">
          <el-table-column prop="epoch" label="Epoch" />
          <el-table-column v-for="column in [['trainLoss','Train Loss'],['testLoss','Test Loss'],['trainAccuracy','Train Accuracy (%)'],['testAccuracy','Test Accuracy (%)'],['learningRate','Learning Rate']]" :key="column[0]" :label="column[1]" min-width="150"><template #default="{row}">{{ display(row[column[0]]) }}</template></el-table-column>
        </el-table>
      </section>
      <section class="panel"><el-collapse><el-collapse-item title="完整训练配置（config.yaml）"><pre>{{ JSON.stringify(selected.config, null, 2) }}</pre></el-collapse-item></el-collapse></section>
      <section class="panel"><h3>训练日志</h3><pre v-if="selected.logs?.length">{{ selected.logs.join('\n') }}</pre><el-empty v-else description="原实验未提供可展示的训练日志" /></section>
    </template>
  </RemoteState>
</template>

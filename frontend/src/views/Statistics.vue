<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { api, getRecognitionRecords, getRecognitionRecordFilters, clearRecognitionRecords } from '../api'
import { ElMessage, ElMessageBox } from 'element-plus'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import SourceMark from '../components/SourceMark.vue'
import DataChart from '../components/DataChart.vue'
import { createHistoryLoader, createModelNameLookup, formatHistoryTime } from '../utils/recognition-history.js'

const isAdmin = computed(() => auth.user.value?.role === 'ADMIN')
const scope = ref(isAdmin.value ? 'all' : 'self')
const scopeLabel = computed(() => (scope.value === 'all' ? '全部用户' : '当前账号'))
const headerDesc = computed(() => `${scopeLabel.value}近7天（含今天，北京时间）的真实识别统计；下方历史列表包含全部日期。`)
const { data, loading, error, reload } = useRemote(() => api.statistics(scope.value))
const { data: models, reload: reloadModels } = useRemote(api.models)
const modelName = computed(() => createModelNameLookup(models.value))
const modelLabels = computed(() => (data.value?.modelNames ?? []).map(modelName.value))
watch(scope, reload, { flush: 'sync' })

const digits = Array.from({ length: 10 }, (_, index) => String(index))
const total = data => (data?.recognitionTrend || []).reduce((sum, value) => sum + value, 0)

const history = ref({ items: [], page: 1, size: 10, total: 0 })
const historyLoading = ref(false)
const historyError = ref('')
const clearing = ref(false)
const filters = ref({ model: '', clientType: '', success: '' })
const filterModels = ref([])
const ownHistoryTotal = ref(null)
const filterLoading = ref(false)
const filterError = ref('')
const hasActiveFilters = computed(() => Boolean(filters.value.model || filters.value.clientType || (filters.value.success !== '' && filters.value.success != null)))

const fetchRecords = (page, size) => getRecognitionRecords(page, size, filters.value)
const loadHistory = createHistoryLoader(fetchRecords, history, historyLoading, historyError)

async function loadFilterOptions() {
  filterLoading.value = true
  filterError.value = ''
  try {
    const options = await getRecognitionRecordFilters()
    filterModels.value = options?.models || []
    ownHistoryTotal.value = options.total
  } catch (e) {
    filterError.value = e.message
  } finally {
    filterLoading.value = false
  }
}

async function clearHistory() {
  if (clearing.value) return
  const token = auth.getToken()
  try {
    await ElMessageBox.confirm('确定清除当前账号的全部识别历史吗？此操作无法恢复，其他用户的历史不受影响。', '清除识别历史', {
      confirmButtonText: '确认清除', cancelButtonText: '取消', type: 'warning',
    })
  } catch { return }
  if (!token || token !== auth.getToken() || clearing.value) return
  clearing.value = true
  try {
    await clearRecognitionRecords(token)
    ownHistoryTotal.value = 0
    filters.value = { model: '', clientType: '', success: '' }
    await Promise.all([loadHistory(1), reload(), loadFilterOptions()])
    ElMessage.success('已清除自己的识别历史')
  } catch (e) { ElMessage.error(e.message) }
  finally { clearing.value = false }
}

function changePage(page) {
  loadHistory(page)
}

function applyFilters() {
  loadHistory(1)
}

function clearFilters() {
  filters.value = { model: '', clientType: '', success: '' }
  loadHistory(1)
}

async function refreshAll() { await Promise.all([reload(), loadHistory(1), loadFilterOptions(), reloadModels()]) }
onMounted(() => { loadFilterOptions(); loadHistory() })
</script>

<template>
  <PageHeader title="统计分析" :desc="headerDesc">
    <template #actions>
      <span v-if="data && !loading && !error" class="mono muted">近7天提交 {{ total(data) }} 次 · 成功 {{ data.successCount }} · 失败 {{ data.failureCount }}</span>
      <el-radio-group v-if="isAdmin" v-model="scope" size="small">
        <el-radio-button value="all">全部用户</el-radio-button>
        <el-radio-button value="self">仅自己</el-radio-button>
      </el-radio-group>
      <SourceMark kind="real" text="真实识别记录" />
      <el-button :loading="loading || historyLoading" :disabled="clearing" @click="refreshAll">刷新统计与历史</el-button>
    </template>
  </PageHeader>

  <div class="page-body">
    <div class="notice">
      <span class="notice-mark" style="background: var(--warn)" />
      <div>
        <b>统计口径：{{ scopeLabel }}，近7个自然日</b>
        <p class="muted" style="margin-top: 2px">
          识别趋势按已保存的提交记录计数（含失败）；数字分布只统计成功结果，数字串按每一位计数；模型使用按成功提交计数。清除历史后统计同步更新。
          <template v-if="scope === 'all'">全部用户范围包含已注销账号留下的匿名记录。</template>
        </p>
      </div>
    </div>

    <RemoteState :loading="loading" :error="error" @retry="reload">
      <template v-if="data">
        <p v-if="total(data) === 0" class="muted" role="status">近7天暂无识别记录，图表显示真实零值。</p>
        <DataChart
          title="识别次数趋势"
          show-all-labels
          :labels="data.dates"
          :series="[{ name: '识别次数', data: data.recognitionTrend }]"
          :height="200"
          source-label="真实识别记录"
          source-kind="real"
        />
        <div class="split">
          <DataChart
            title="成功结果的数字分布（逐位）"
            type="bar"
            :labels="digits"
            :series="[{ name: '次数', data: data.digitDistribution }]"
            :height="200"
            source-label="真实识别记录"
            source-kind="real"
          />
          <DataChart
            v-if="modelLabels.length"
            title="模型使用统计（成功提交）"
            type="bar"
            horizontal
            :labels="modelLabels"
            :series="[{ name: '成功提交', data: data.modelUsage }]"
            :height="Math.max(220, modelLabels.length * 68 + 60)"
            source-label="真实识别记录"
            source-kind="real"
          />
          <section v-else class="panel">
            <div class="panel-head"><h2 class="panel-title">模型使用统计（成功提交）</h2></div>
            <p class="muted" style="padding: 24px">近7天暂无成功识别记录。</p>
          </section>
        </div>
      </template>
    </RemoteState>

    <section class="panel">
      <div class="panel-head">
        <h2 class="panel-title">识别历史</h2>
        <el-button type="danger" plain :loading="clearing" :disabled="filterLoading || clearing || ownHistoryTotal === 0" @click="clearHistory">清除全部历史</el-button>
        <span class="panel-meta mono">仅当前账号 · 倒序</span>
      </div>
      <div class="history-filters">
        <el-select v-model="filters.model" clearable placeholder="全部模型" :loading="filterLoading" :disabled="!!filterError" @change="applyFilters">
          <el-option v-for="id in filterModels" :key="id" :value="id" :label="modelName(id)" />
        </el-select>
        <el-select v-model="filters.clientType" clearable placeholder="全部来源" @change="applyFilters">
          <el-option label="网页" value="WEB" />
          <el-option label="安卓" value="ANDROID" />
        </el-select>
        <el-select v-model="filters.success" clearable placeholder="全部状态" @change="applyFilters">
          <el-option label="成功" :value="1" />
          <el-option label="失败" :value="0" />
        </el-select>
        <el-button v-if="hasActiveFilters" link @click="clearFilters">清除筛选</el-button>
        <span v-if="filterError" class="muted" role="alert">筛选选项加载失败：{{ filterError }}</span>
      </div>
      <div v-if="historyError" class="notice" role="alert" style="margin-bottom: 14px">
        <span class="notice-mark" style="background: var(--danger)" />
        <div>
          <b>历史加载失败</b>
          <p class="muted" style="margin-top: 2px">{{ historyError }}</p>
        </div>
      </div>
      <el-table v-loading="historyLoading" :data="history.items" empty-text="暂无识别历史">
        <el-table-column label="时间（北京时间）" min-width="180">
          <template #default="{ row }">{{ formatHistoryTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="来源" width="90">
          <template #default="{ row }">{{ row.clientType === 'ANDROID' ? '安卓' : row.clientType === 'WEB' ? '网页' : row.clientType }}</template>
        </el-table-column>
        <el-table-column label="识别结果" min-width="110">
          <template #default="{ row }">{{ row.predictedText ?? (row.predictedDigit == null ? '—' : String(row.predictedDigit)) }}</template>
        </el-table-column>
        <el-table-column label="置信度 / 均值" min-width="145">
          <template #default="{ row }">{{ row.confidence == null ? '—' : (row.confidence * 100).toFixed(2) + '%' + (row.predictedDigit == null ? '（均值）' : '') }}</template>
        </el-table-column>
        <el-table-column label="模型" min-width="150">
          <template #default="{ row }">{{ modelName(row.modelId) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.success === 1 ? 'success' : 'danger'">{{ row.success === 1 ? '成功' : '失败' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="错误码" width="90">
          <template #default="{ row }">{{ row.errorCode || '—' }}</template>
        </el-table-column>
        <el-table-column label="耗时" width="100">
          <template #default="{ row }">{{ row.latencyMs }} ms</template>
        </el-table-column>
      </el-table>
      <div style="margin-top: 14px; display: flex; justify-content: flex-end">
        <el-pagination
          background
          layout="prev, pager, next, total"
          :total="history.total"
          :page-size="history.size"
          :current-page="history.page"
          @current-change="changePage"
        />
      </div>
    </section>
  </div>
</template>

<style scoped>
.history-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}

.history-filters .el-select {
  width: 200px;
}
</style>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { api, getRecognitionRecords, getRecognitionRecordFilters, clearRecognitionRecords } from '../api'
import { ElMessage, ElMessageBox } from 'element-plus'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import AppIcon from '../components/AppIcon.vue'
import DataChart from '../components/DataChart.vue'
import { createHistoryLoader, createModelNameLookup, formatHistoryTime } from '../utils/recognition-history.js'

const isAdmin = computed(() => auth.user.value?.role === 'ADMIN')
const scope = ref(isAdmin.value ? 'all' : 'self')
const scopeLabel = computed(() => (scope.value === 'all' ? '全部用户' : '当前账号'))
const headerDesc = '查看近 7 天的识别表现，或按模型、来源和状态查找自己的历史记录。'
const { data, loading, error, reload } = useRemote(() => api.statistics(scope.value))
const { data: models, reload: reloadModels } = useRemote(api.models)
const modelName = computed(() => createModelNameLookup(models.value))
const modelLabels = computed(() => (data.value?.modelNames ?? []).map(modelName.value))
watch(scope, reload, { flush: 'sync' })

const digits = Array.from({ length: 10 }, (_, index) => String(index))
const number = new Intl.NumberFormat('zh-CN')
const percentage = new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 1 })
const total = computed(() => (data.value?.recognitionTrend || []).reduce((sum, value) => sum + value, 0))
const metrics = computed(() => [
  { label: '识别提交', value: number.format(total.value), icon: 'stats', tone: 'blue' },
  { label: '成功识别', value: number.format(data.value?.successCount ?? 0), icon: 'check', tone: 'teal' },
  { label: '识别失败', value: number.format(data.value?.failureCount ?? 0), icon: 'alert', tone: 'amber' },
  { label: '识别成功率', value: total.value ? percentage.format(data.value.successCount / total.value) : '—', icon: 'monitor', tone: 'violet' },
])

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
      <el-radio-group v-if="isAdmin" v-model="scope" aria-label="统计范围">
        <el-radio-button value="all">全部用户</el-radio-button>
        <el-radio-button value="self">仅自己</el-radio-button>
      </el-radio-group>
      <el-button :loading="loading || historyLoading" :disabled="clearing" @click="refreshAll">
        <AppIcon v-if="!loading && !historyLoading" name="refresh" :size="16" class="refresh-icon" />
        刷新数据
      </el-button>
    </template>
  </PageHeader>

  <div class="page-body">
    <div class="stats-period">
      <div class="stats-period-title">
        <h2>近 7 天概况</h2>
        <span>{{ scopeLabel }} · 北京时间</span>
      </div>
      <details class="stats-method">
        <summary>统计口径</summary>
        <p>
          趋势统计已保存的成功和失败记录。数字分布仅统计成功结果，数字串逐位计数。模型使用统计仅计成功提交。
          <template v-if="scope === 'all'">全部用户范围含已注销账号的匿名记录。</template>
        </p>
      </details>
    </div>

    <RemoteState :loading="loading" :error="error" @retry="reload">
      <template v-if="data">
        <dl class="stats-metrics">
          <div v-for="metric in metrics" :key="metric.label" class="panel stats-metric" :data-tone="metric.tone">
            <dt>
              {{ metric.label }}
              <span class="stats-metric-icon"><AppIcon :name="metric.icon" :size="19" /></span>
            </dt>
            <dd>{{ metric.value }}</dd>
          </div>
        </dl>
        <p v-if="total === 0" class="muted" role="status">近 7 天暂无识别记录。</p>
        <DataChart
          title="识别次数趋势"
          show-all-labels
          integer-ticks
          :labels="data.dates"
          :series="[{ name: '识别次数', data: data.recognitionTrend }]"
          :height="244"
          source-label=""
        />
        <div class="split stats-breakdown">
          <DataChart
            title="数字分布"
            description="成功结果 · 按位统计"
            type="bar"
            integer-ticks
            :labels="digits"
            :series="[{ name: '次数', data: data.digitDistribution }]"
            :height="228"
            source-label=""
          />
          <DataChart
            v-if="modelLabels.length"
            title="模型使用"
            description="按成功提交次数统计"
            type="bar"
            horizontal
            :labels="modelLabels"
            :series="[{ name: '成功提交', data: data.modelUsage }]"
            :height="Math.max(228, modelLabels.length * 54 + 52)"
            source-label=""
          />
          <section v-else class="panel stats-no-models">
            <div class="panel-head">
              <div>
                <h2 class="panel-title">模型使用</h2>
                <p class="muted">按成功提交次数统计</p>
              </div>
            </div>
            <div class="empty">
              <AppIcon name="models" :size="22" />
              <b>近 7 天暂无成功识别记录</b>
            </div>
          </section>
        </div>
      </template>
    </RemoteState>

    <section class="panel stats-history">
      <div class="panel-head">
        <div>
          <h2 class="panel-title">识别历史</h2>
          <p class="muted">当前账号 · 全部日期 · 最新优先</p>
        </div>
        <el-button type="danger" plain :loading="clearing" :disabled="filterLoading || clearing || ownHistoryTotal === 0" @click="clearHistory">清除全部历史</el-button>
      </div>
      <div class="history-filters">
        <el-select v-model="filters.model" clearable aria-label="按模型筛选" placeholder="全部模型" :loading="filterLoading" :disabled="!!filterError" @change="applyFilters">
          <el-option v-for="id in filterModels" :key="id" :value="id" :label="modelName(id)" />
        </el-select>
        <el-select v-model="filters.clientType" clearable aria-label="按来源筛选" placeholder="全部来源" @change="applyFilters">
          <el-option label="网页" value="WEB" />
          <el-option label="安卓" value="ANDROID" />
        </el-select>
        <el-select v-model="filters.success" clearable aria-label="按状态筛选" placeholder="全部状态" @change="applyFilters">
          <el-option label="成功" :value="1" />
          <el-option label="失败" :value="0" />
        </el-select>
        <el-button v-if="hasActiveFilters" link @click="clearFilters">清除筛选</el-button>
        <span v-if="filterError" class="muted" role="alert">筛选选项加载失败：{{ filterError }}</span>
      </div>
      <div v-if="historyError" class="notice history-error" role="alert">
        <span class="notice-mark" />
        <div>
          <b>历史加载失败</b>
          <p class="muted" style="margin-top: 2px">{{ historyError }}</p>
        </div>
      </div>
      <el-table v-loading="historyLoading" :data="history.items" empty-text="暂无识别历史" stripe>
        <el-table-column label="时间（北京时间）" min-width="180">
          <template #default="{ row }"><span class="mono">{{ formatHistoryTime(row.createdAt) }}</span></template>
        </el-table-column>
        <el-table-column label="来源" width="90">
          <template #default="{ row }">{{ row.clientType === 'ANDROID' ? '安卓' : row.clientType === 'WEB' ? '网页' : row.clientType }}</template>
        </el-table-column>
        <el-table-column label="识别结果" min-width="110">
          <template #default="{ row }"><b class="mono">{{ row.predictedText ?? (row.predictedDigit == null ? '—' : String(row.predictedDigit)) }}</b></template>
        </el-table-column>
        <el-table-column label="置信度 / 均值" min-width="145">
          <template #default="{ row }">{{ row.confidence == null ? '—' : (row.confidence * 100).toFixed(2) + '%' + (row.predictedDigit == null ? '（均值）' : '') }}</template>
        </el-table-column>
        <el-table-column label="模型" min-width="150" show-overflow-tooltip>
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
      <div class="history-pagination">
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
.refresh-icon {
  margin-inline-end: 6px;
}

.stats-period,
.stats-period-title {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px 14px;
}

.stats-period {
  justify-content: space-between;
}

.stats-period h2 {
  font-size: 17px;
  font-weight: 700;
}

.stats-period-title span,
.stats-method {
  color: var(--ink-3);
  font-size: 12px;
}

.stats-method {
  max-width: 54ch;
}

.stats-method summary {
  cursor: pointer;
}

.stats-method p {
  margin-top: 7px;
}

.stats-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.stats-metric {
  --metric-tone: #315fd9;
  --metric-surface: #edf2ff;
  position: relative;
  padding: 18px 20px;
}

.stats-metric[data-tone='teal'] {
  --metric-tone: #087b72;
  --metric-surface: #e5f5f1;
}

.stats-metric[data-tone='amber'] {
  --metric-tone: #986225;
  --metric-surface: #fff4e5;
}

.stats-metric[data-tone='violet'] {
  --metric-tone: #7252b0;
  --metric-surface: #f3edff;
}

.stats-metric dt {
  padding-right: 35px;
  color: var(--ink-3);
  font-size: 13px;
  font-weight: 600;
}

.stats-metric dd {
  margin-top: 6px;
  color: var(--ink);
  font-size: clamp(23px, 2.45vw, 36px);
  font-weight: 750;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.025em;
  line-height: 1.16;
  overflow-wrap: anywhere;
}

.stats-metric-icon {
  position: absolute;
  top: 16px;
  right: 18px;
  display: grid;
  width: 33px;
  height: 33px;
  place-items: center;
  border-radius: 10px;
  color: var(--metric-tone);
  background: var(--metric-surface);
}

.stats-breakdown {
  align-items: stretch;
}

.stats-no-models .empty {
  min-height: 228px;
}

.stats-no-models .empty b {
  margin-top: 8px;
}

.history-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding: 16px 18px;
}

.history-filters .el-select {
  flex: 1 1 130px;
  width: auto;
  max-width: 220px;
}

.history-filters [role='alert'] {
  flex: 1 0 100%;
}

.history-error {
  margin: 0 18px 14px;
}

.history-pagination {
  display: flex;
  justify-content: flex-end;
  padding: 12px 18px;
}

@media (max-width: 1050px) {
  .stats-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 12px;
  }
}

@media (max-width: 440px) {
  .stats-metric {
    padding: 14px 12px;
  }

  .stats-metric-icon {
    top: 12px;
    right: 10px;
    width: 28px;
    height: 28px;
  }

  .history-filters .el-select {
    max-width: none;
  }
}
</style>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { api, getRecognitionRecords, getRecognitionRecordFilters, clearRecognitionRecords } from '../api'
import { ElMessage, ElMessageBox } from 'element-plus'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import AppIcon from '../components/AppIcon.vue'
import DataChart from '../components/DataChart.vue'
import LazySelect from '../components/LazySelect.vue'
import { createHistoryLoader, createModelNameLookup, formatHistoryTime } from '../utils/recognition-history.js'
import { statisticsCsv } from '../utils/statistics-export.js'

const isAdmin = computed(() => auth.user.value?.role === 'ADMIN')
const scope = ref(isAdmin.value ? 'all' : 'self')
const { data, loading, error, reload } = useRemote(() => api.statistics(scope.value))
const { data: models, reload: reloadModels } = useRemote(api.models)
const modelName = computed(() => createModelNameLookup(models.value))
const modelLabels = computed(() => (data.value?.modelNames ?? []).map(modelName.value))
watch(scope, reload, { flush: 'sync' })

const digits = Array.from({ length: 10 }, (_, index) => String(index))
const number = new Intl.NumberFormat('zh-CN')
const percentage = new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 1 })
const total = computed(() => (data.value?.recognitionTrend || []).reduce((sum, value) => sum + value, 0))
const digitTotal = computed(() => (data.value?.digitDistribution || []).reduce((sum, value) => sum + value, 0))
const successRate = computed(() => (total.value ? percentage.format((data.value?.successCount ?? 0) / total.value) : '—'))
const outcome = computed(() => total.value
  ? `成功 ${number.format(data.value?.successCount ?? 0)} · 失败 ${number.format(data.value?.failureCount ?? 0)} · 成功率 ${successRate.value}`
  : '近 7 天暂无识别记录')

const history = ref({ items: [], page: 1, size: 10, total: 0 })
const historyLoading = ref(false)
const historyError = ref('')
const clearing = ref(false)
const filters = ref({ model: '', clientType: '', success: '' })
const filterModels = ref([])
const filterGroups = computed(() => [{
  options: filterModels.value.map(id => ({ value: id, label: modelName.value(id) })),
}])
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

function exportCsv() {
  if (!data.value) return
  const blob = new Blob([statisticsCsv(data.value, scope.value)], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `识别统计_${new Date().toISOString().slice(0, 10)}.csv`
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
  ElMessage.success('已导出当前统计 CSV')
}

const verifiedCorrect = computed(() => data.value?.verifiedCorrect ?? 0)
const verifiedIncorrect = computed(() => data.value?.verifiedIncorrect ?? 0)
const verifiedTotal = computed(() => verifiedCorrect.value + verifiedIncorrect.value)
const verifiedRate = computed(() => verifiedTotal.value ? percentage.format(verifiedCorrect.value / verifiedTotal.value) : '—')
const lowConfidence = computed(() => data.value?.lowConfidenceCount ?? 0)
const active = ref('trend')
const sections = computed(() => [
  {
    key: 'trend', label: '识别次数', icon: 'stats',
    value: number.format(total.value), unit: '次',
    desc: '近 7 天提交 · 成功与失败',
  },
  {
    key: 'verify', label: '人工判定', icon: 'check',
    value: number.format(verifiedTotal.value), unit: '条',
    desc: verifiedTotal.value
      ? `正确 ${number.format(verifiedCorrect.value)} · 错误 ${number.format(verifiedIncorrect.value)}`
      : '识别结果页人工标记',
  },
  {
    key: 'digits', label: '数字分布', icon: 'grid',
    value: number.format(digitTotal.value), unit: '位',
    desc: '仅成功结果 · 数字串按位',
  },
  {
    key: 'models', label: '模型使用', icon: 'models',
    value: number.format((data.value?.modelNames || []).length), unit: '个',
    desc: '按成功提交次数',
  },
  {
    key: 'history', label: '识别历史', icon: 'overview',
    value: number.format(ownHistoryTotal.value ?? history.value.total ?? 0), unit: '条',
    desc: '当前账号 · 全部日期',
  },
])
const current = computed(() => sections.value.find(item => item.key === active.value) || sections.value[0])
</script>

<template>
  <div class="page-body">
    <div class="page-toolbar">
      <span class="toolbar-note">近 7 天 · 北京时间</span>
      <el-radio-group v-if="isAdmin" v-model="scope" aria-label="统计范围">
        <el-radio-button value="all">全部用户</el-radio-button>
        <el-radio-button value="self">仅自己</el-radio-button>
      </el-radio-group>
      <el-button v-if="isAdmin" :disabled="!data || loading" @click="exportCsv">导出 CSV</el-button>
      <el-button :loading="loading || historyLoading" :disabled="clearing" @click="refreshAll">刷新数据</el-button>
    </div>

    <div class="portfolio" role="tablist" aria-label="统计口径">
      <button
        v-for="(item, index) in sections"
        :key="item.key"
        type="button"
        role="tab"
        class="portfolio-tile"
        :class="{ 'is-active': active === item.key }"
        :aria-selected="active === item.key"
        @click="active = item.key"
      >
        <span class="tile-top">
          <span class="tile-index mono">{{ String(index + 1).padStart(2, '0') }}</span>
          <AppIcon :name="item.icon" :size="16" />
        </span>
        <span class="tile-label">{{ item.label }}</span>
        <span class="tile-value">
          {{ item.value }}<small>{{ item.unit }}</small>
        </span>
        <span class="tile-desc">{{ item.desc }}</span>
      </button>
    </div>

    <RemoteState :loading="loading" :error="error" @retry="reload">
      <template v-if="data">
        <DataChart
          v-if="active === 'trend'"
          title="识别次数趋势"
          :description="outcome"
          show-all-labels
          integer-ticks
          :labels="data.dates.map(value => value.slice(5))"
          :series="[{ name: '识别次数', data: data.recognitionTrend }]"
          :height="300"
          source-label="统计口径 · 提交次数"
        />
        <DataChart
          v-else-if="active === 'digits'"
          title="数字分布"
          description="成功结果 · 数字串按位计数"
          type="bar"
          integer-ticks
          :labels="digits"
          :series="[{ name: '次数', data: data.digitDistribution }]"
          :height="300"
          source-label="统计口径 · 成功结果"
        />
        <DataChart
          v-else-if="active === 'models' && modelLabels.length"
          title="模型使用"
          description="按成功提交次数统计"
          type="bar"
          horizontal
          integer-ticks
          :labels="modelLabels"
          :series="[{ name: '成功提交', data: data.modelUsage }]"
          :height="Math.max(260, modelLabels.length * 54 + 70)"
          source-label="统计口径 · 成功提交"
        />
        <section v-else-if="active === 'models'" class="panel">
          <div class="panel-head">
            <h2 class="panel-title">模型使用</h2>
            <span class="panel-meta">按成功提交次数统计</span>
          </div>
          <div class="empty">
            <AppIcon name="models" :size="22" />
            <b>近 7 天暂无成功识别记录</b>
            <p>完成一次识别后，使用次数会出现在这里。</p>
          </div>
        </section>

        <template v-else-if="active === 'verify'">
          <section class="panel verify-panel">
            <div class="panel-head">
              <h2 class="panel-title">人工判定</h2>
              <span class="panel-meta">近 7 天 · 识别结果页手动标记</span>
            </div>
            <div class="verify-kpis">
              <div><span class="label">正确</span><b class="mono">{{ number.format(verifiedCorrect) }}</b></div>
              <div><span class="label">错误</span><b class="mono">{{ number.format(verifiedIncorrect) }}</b></div>
              <div><span class="label">未判定</span><b class="mono">{{ number.format(data.unverified ?? 0) }}</b></div>
              <div><span class="label">人工正确率</span><b class="mono">{{ verifiedRate }}</b></div>
              <div><span class="label">低质样本 &lt; 0.4</span><b class="mono">{{ number.format(lowConfidence) }}</b></div>
            </div>
            <p class="verify-note muted">
              人工判定对应结果页的「正确 / 错误」；未标记的结果计为未判定，不参与正确率。成功识别的置信度低于 0.4 时计为低质样本。
            </p>
          </section>
          <DataChart
            v-if="verifiedTotal"
            title="人工判定趋势"
            description="按识别发生日统计被标记为正确 / 错误的条数"
            show-all-labels
            integer-ticks
            :labels="data.dates"
            :series="[{ name: '正确', data: data.verifiedCorrectTrend }, { name: '错误', data: data.verifiedIncorrectTrend }]"
            :height="260"
            source-label="统计口径 · 人工判定"
          />
          <section v-else class="panel">
            <div class="empty">
              <AppIcon name="check" :size="22" />
              <b>近 7 天还没有人工判定</b>
              <p>在数字识别页对结果点「正确」或「错误」后，这里会显示正确率与趋势。</p>
            </div>
          </section>
        </template>

        <section v-else class="panel history-panel">
          <div class="panel-head">
            <div>
              <h2 class="panel-title">识别历史</h2>
              <p class="muted">当前账号 · 全部日期 · 最新优先</p>
            </div>
            <el-button type="danger" plain :loading="clearing" :disabled="filterLoading || clearing || ownHistoryTotal === 0" @click="clearHistory">清除全部历史</el-button>
          </div>
          <div class="history-filters">
            <LazySelect v-model="filters.model" clearable aria-label="按模型筛选" placeholder="全部模型" :loading="filterLoading" :disabled="!!filterError" :groups="filterGroups" @change="applyFilters" />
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
            <el-table-column label="识别状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.success === 1 ? 'success' : 'danger'">{{ row.success === 1 ? '成功' : '失败' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="判定结果" width="100">
              <template #default="{ row }">
                <span v-if="row.verified === 1" class="verify-tag is-correct">正确</span>
                <span v-else-if="row.verified === 0" class="verify-tag is-wrong">错误</span>
                <span v-else class="muted">—</span>
              </template>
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
      </template>
    </RemoteState>
  </div>
</template>

<style scoped>
.page-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
}

.toolbar-note {
  margin-right: auto;
  color: var(--ink-3);
  font-size: 12px;
}

.portfolio {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 14px;
}

.portfolio-tile {
  display: grid;
  gap: 4px;
  padding: 16px 18px 15px;
  border: 1px solid var(--rule);
  border-radius: var(--card-radius);
  background: var(--paper);
  box-shadow: var(--card-shadow);
  text-align: left;
  cursor: pointer;
  transition: border-color 150ms ease, background 150ms ease, box-shadow 150ms ease, transform 150ms ease;
}

.portfolio-tile:hover {
  border-color: var(--rule-strong);
  transform: translateY(-1px);
}

.portfolio-tile.is-active {
  border-color: var(--accent);
  background: #f7faff;
  box-shadow: 0 0 0 1px var(--accent), var(--card-shadow);
}

.tile-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--ink-4);
}

.portfolio-tile.is-active .tile-top {
  color: var(--accent);
}

.tile-index {
  font-size: 11px;
  letter-spacing: 0.08em;
}

.tile-label {
  margin-top: 6px;
  font-size: 13px;
  font-weight: 700;
  color: var(--ink-2);
}

.portfolio-tile.is-active .tile-label {
  color: var(--ink);
}

.tile-value {
  margin-top: 2px;
  font-family: var(--mono);
  font-variant-numeric: tabular-nums;
  font-size: 30px;
  font-weight: 600;
  line-height: 1.15;
  letter-spacing: -0.02em;
  color: var(--ink);
}

.tile-value small {
  margin-left: 4px;
  font-family: var(--sans);
  font-size: 12px;
  font-weight: 500;
  color: var(--ink-3);
}

.tile-desc {
  font-size: 11.5px;
  color: var(--ink-3);
}

.history-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding: 14px 18px;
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

.portfolio-tile:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}

.verify-kpis {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 1px;
  margin: 0 18px 14px;
  border: 1px solid var(--rule);
  border-radius: var(--control-radius);
  background: var(--rule);
  overflow: hidden;
}

.verify-kpis > div {
  display: grid;
  gap: 4px;
  padding: 12px 14px;
  background: var(--paper);
}

.verify-kpis .label {
  color: var(--ink-3);
  font-size: 11px;
}

.verify-kpis b {
  color: var(--ink);
  font-size: 20px;
  font-weight: 600;
}

.verify-note {
  margin: 0 18px 16px;
}

.verify-tag {
  font-size: 12px;
}

.verify-tag.is-correct {
  color: var(--ok);
}

.verify-tag.is-wrong {
  color: var(--bad);
}

@media (max-width: 1080px) {
  .portfolio {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .verify-kpis {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 560px) {
  .portfolio {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }

  .portfolio-tile {
    padding: 14px 14px 12px;
  }

  .tile-value {
    font-size: 24px;
  }

  .history-filters .el-select {
    max-width: none;
  }

  .page-toolbar {
    justify-content: flex-start;
  }

  .toolbar-note {
    flex-basis: 100%;
  }
}

@media (max-width: 360px) {
  .portfolio {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>

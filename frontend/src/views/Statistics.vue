<script setup>
import { onMounted, ref } from 'vue'
import { api, getRecognitionRecords, clearRecognitionRecords } from '../api'
import { ElMessage, ElMessageBox } from 'element-plus'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import SourceMark from '../components/SourceMark.vue'
import DataChart from '../components/DataChart.vue'
import { createHistoryLoader, formatHistoryTime } from '../utils/recognition-history.js'

const { data, loading, error, reload } = useRemote(api.statistics)
const digits = Array.from({ length: 10 }, (_, index) => String(index))
const total = data => (data?.recognitionTrend || []).reduce((sum, value) => sum + value, 0)

const history = ref({ items: [], page: 1, size: 10, total: 0 })
const historyLoading = ref(false)
const historyError = ref('')
const clearing = ref(false)
async function clearHistory() {
  const token = auth.getToken()
  try {
    await ElMessageBox.confirm('确定清除当前账号的全部识别历史吗？此操作无法恢复，其他用户的历史不受影响。', '清除识别历史', {
      confirmButtonText: '确认清除', cancelButtonText: '取消', type: 'warning',
    })
  } catch { return }
  if (token !== auth.getToken()) return
  clearing.value = true
  try {
    await clearRecognitionRecords(token)
    await Promise.all([loadHistory(1), reload()])
    ElMessage.success('已清除自己的识别历史')
  } catch (e) { ElMessage.error(e.message) }
  finally { clearing.value = false }
}
const loadHistory = createHistoryLoader(getRecognitionRecords, history, historyLoading, historyError)
function changePage(page) {
  loadHistory(page)
}
async function refreshAll() { await Promise.all([reload(), loadHistory(1)]) }
onMounted(loadHistory)
</script>

<template>
  <PageHeader title="统计分析" desc="当前账号近7天（含今天，北京时间）的真实识别统计；下方历史列表包含全部日期。">
    <template #actions>
      <span v-if="data" class="mono muted">近7天提交 {{ total(data) }} 次 · 成功 {{ data.successCount }} · 失败 {{ data.failureCount }}</span>
      <SourceMark kind="real" text="真实识别记录" />
      <el-button :loading="loading || historyLoading" :disabled="clearing" @click="refreshAll">刷新统计与历史</el-button>
    </template>
  </PageHeader>

  <div class="page-body">
    <div class="notice">
      <span class="notice-mark" style="background: var(--warn)" />
      <div>
        <b>统计口径：仅当前账号，近7个自然日</b>
        <p class="muted" style="margin-top: 2px">
          识别趋势按已保存的提交记录计数（含失败）；数字分布只统计成功结果，数字串按每一位计数；模型使用按成功提交计数。清除历史后统计同步更新。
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
            v-if="data.modelNames.length"
            title="模型使用统计（成功提交）"
            type="bar"
            horizontal
            :labels="data.modelNames"
            :series="[{ name: '成功提交', data: data.modelUsage }]"
            :height="Math.max(220, data.modelNames.length * 68 + 60)"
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
        <el-button type="danger" plain :loading="clearing" :disabled="loading || historyLoading || clearing || history.total === 0" @click="clearHistory">清除全部历史</el-button>
        <span class="panel-meta mono">仅当前账号 · 倒序</span>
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
        <el-table-column prop="modelId" label="模型" min-width="150" />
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

<script setup>
import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, deleteModel } from '../api'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import SourceMark from '../components/SourceMark.vue'
import Stamp from '../components/Stamp.vue'
import AppIcon from '../components/AppIcon.vue'
import { formatBeijingTime } from '../utils/time.js'

const { data, loading, error, reload } = useRemote(api.models)
const detail = ref(null)
const keyword = ref('')
const activity = ref('')
const isAdmin = computed(() => auth.user.value?.role === 'ADMIN')
const deleting = ref(false)
const removable = model => /^model-train_[0-9a-f]{32}$/.test(model.id) || model.snapshot === true
const filtered = computed(() => {
  const text = keyword.value.trim().toLowerCase()
  return (data.value || []).filter(model => {
    if (activity.value === 'active' && !model.active) return false
    if (activity.value === 'inactive' && model.active) return false
    if (!text) return true
    return [model.name, model.id, model.architecture, model.experimentId, model.datasetId]
      .some(value => String(value || '').toLowerCase().includes(text))
  })
})
const hasFilters = computed(() => Boolean(keyword.value.trim() || activity.value))
function clearFilters() { keyword.value = ''; activity.value = '' }

async function removeModel(model) {
  const token = auth.getToken()
  try {
    await ElMessageBox.confirm(
      model.snapshot
        ? `删除快照「${model.name}」？只删除这个快照文件，不影响训练任务和其他权重。`
        : `永久删除 ${model.id} 的权重及检查点？所有选用此模型的账号将回到默认模型。`,
      model.snapshot ? '删除权重快照' : '删除模型',
      { type: 'warning', confirmButtonText: '永久删除', cancelButtonText: '取消' })
  } catch { return }
  if (!token || token !== auth.getToken() || deleting.value) return
  deleting.value = true
  try {
    await deleteModel(model.id)
    if (detail.value?.id === model.id) detail.value = null
    await reload()
    ElMessage.success(model.snapshot ? '权重快照已删除' : '模型及权重已删除')
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    deleting.value = false
  }
}
const display = value => (value === null || value === undefined || value === '' ? '未记录' : value)
const roles = {
  best: '最佳推理权重',
  final: '最终轮权重',
  checkpoint_best: '最佳训练 checkpoint',
  checkpoint_last: '最后训练 checkpoint',
  snapshot: '手动权重快照',
}
</script>

<template>
  <div class="page-body">
    <div class="page-toolbar">
      <span class="toolbar-note">按名称、标识、架构或实验筛选；筛选只作用于当前列表。</span>
      <el-input v-model="keyword" clearable placeholder="搜索模型" aria-label="搜索模型" style="width: 220px" />
      <el-select v-model="activity" clearable placeholder="全部推理状态" aria-label="按推理状态筛选" style="width: 150px">
        <el-option label="正在用于推理" value="active" />
        <el-option label="未用于推理" value="inactive" />
      </el-select>
      <el-button v-if="hasFilters" link @click="clearFilters">清除筛选</el-button>
    </div>
    <RemoteState :loading="loading" :error="error" :empty="data?.length === 0" empty-title="还没有登记模型" @retry="reload">
      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">模型列表</h2>
          <span class="panel-meta">
            <SourceMark kind="real" text="真实模型 · 当前账号" />
            <span>{{ filtered.length }} / {{ data?.length || 0 }} 个模型 · 当前推理使用「在用」权重</span>
          </span>
        </div>
        <div class="table-frame">
          <table class="grid">
            <thead>
              <tr>
                <th>模型名称 / 标识</th>
                <th>架构</th>
                <th>关联实验</th>
                <th>最佳 Test Accuracy</th>
                <th>推理状态</th>
                <th style="text-align: right">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="model in filtered" :key="model.id">
                <td class="is-key">
                  <b>{{ model.name || model.id }}</b>
                  <span v-if="model.snapshot" class="snapshot-tag">快照</span>
                  <div class="muted mono model-id" :title="model.id">{{ model.id }}</div>
                </td>
                <td>{{ display(model.architecture) }}</td>
                <td class="mono">{{ display(model.experimentId) }}</td>
                <td class="mono">
                  {{ model.accuracy == null ? '未记录' : model.accuracy.toFixed(2) + '%' }}
                  <span class="muted">· E{{ display(model.bestEpoch) }}</span>
                </td>
                <td>
                  <span class="status" :data-state="model.active ? 'running' : 'cancelled'">
                    {{ model.active ? '正在用于推理' : '未用于推理' }}
                  </span>
                </td>
                <td style="text-align: right; white-space: nowrap">
                  <el-button link @click="detail = model">详情</el-button>
                  <el-button v-if="isAdmin && removable(model)" link type="danger" :disabled="deleting" @click="removeModel(model)">删除</el-button>
                </td>
              </tr>
              <tr v-if="!filtered.length">
                <td colspan="6" class="muted" style="padding: 28px 14px; text-align: center">没有匹配的模型，请调整筛选条件。</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="panel-foot">
          <span>每个账号只有一个当前模型；切换不影响已提交的识别请求。</span>
          <RouterLink to="/recognition" style="color: var(--ink-3)">去试识别 →</RouterLink>
        </div>
      </section>
    </RemoteState>
  </div>

  <el-drawer :model-value="!!detail" size="720px" @close="detail = null">
    <template #header>
      <div>
        <h2 class="record-title">{{ detail?.name || detail?.id }}</h2>
        <p class="muted mono">{{ detail?.id }}</p>
        <p class="record-sub mono">模型记录 · {{ detail?.architecture }} · {{ display(detail?.version) }}</p>
      </div>
    </template>
    <template v-if="detail">
      <div class="row is-between" style="margin-bottom: 14px">
        <span class="muted">指标与权重来自真实实验文件，只读。</span>
        <Stamp :state="detail.active ? 'active' : 'cancelled'" :text="detail.active ? '在用' : '未用'" />
      </div>

      <dl class="fields">
        <div><dt>关联实验</dt><dd class="mono">{{ display(detail.experimentId) }}</dd></div>
        <div v-if="detail.snapshot"><dt>来源</dt><dd>权重快照 · {{ detail.snapshotSource === 'best' ? '当前最佳' : '当前权重' }} · E{{ display(detail.bestEpoch) }}</dd></div>
        <div><dt>训练数据集</dt><dd class="mono">{{ display(detail.datasetId) }}</dd></div>
        <div><dt>训练时间</dt><dd class="mono">{{ formatBeijingTime(detail.trainedAt) }}</dd></div>
        <div><dt>最佳 Test Accuracy</dt><dd class="mono">{{ detail.accuracy == null ? '未记录' : detail.accuracy.toFixed(2) + '%' }} · E{{ display(detail.bestEpoch) }}</dd></div>
        <div><dt>权重角色</dt><dd>{{ roles[detail.weightType] || display(detail.weightType) }}</dd></div>
        <div><dt>默认推理权重</dt><dd class="mono">{{ detail.defaultWeight || 'best_model.pth' }}</dd></div>
      </dl>

      <p class="muted" style="margin: 16px 0 10px">
        指标来源：{{ display(detail.metricSource) }}。文件修改时间不作为训练时间；训练 checkpoint 不是额外的模型架构。
      </p>

      <div class="panel is-plain">
        <div class="panel-head">
          <h2 class="panel-title">权重文件</h2>
          <span class="panel-meta">{{ detail.weights?.length || 0 }} 个</span>
        </div>
        <div class="table-frame">
          <table class="grid">
            <thead>
              <tr><th>角色</th><th>相对路径</th><th>状态</th><th>大小</th></tr>
            </thead>
            <tbody>
              <tr v-for="weight in detail.weights || []" :key="weight.path">
                <td>{{ roles[weight.role] || weight.role }}</td>
                <td class="mono">{{ weight.path }}</td>
                <td>
                  <span class="status" :data-state="weight.exists ? 'done' : 'failed'">{{ weight.exists ? '存在' : '缺失' }}</span>
                </td>
                <td class="mono" style="white-space: nowrap">{{ weight.sizeBytes == null ? '—' : (weight.sizeBytes / 1024).toFixed(0) + ' KB' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="notice" style="margin-top: 16px">
        <span class="notice-mark" style="background: var(--ink-4)" />
        <div>
          <b>切换推理模型</b>
          <p class="muted" style="margin-top: 2px">请前往数字识别页面选择当前账号使用的模型；此处仅查看模型信息。</p>
        </div>
      </div>

      <div class="row" style="margin-top: 16px">
        <RouterLink to="/recognition" class="row" style="gap: 6px">前往识别（使用当前模型） <AppIcon name="arrow" :size="14" /></RouterLink>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.snapshot-tag {
  display: inline-block;
  margin-left: 6px;
  padding: 1px 6px;
  border: 1px solid var(--rule);
  border-radius: 999px;
  font-size: 10px;
  font-weight: 500;
  color: var(--ink-3);
  vertical-align: 1px;
}

.model-id {
  max-width: 360px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>

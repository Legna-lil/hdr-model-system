<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import SourceMark from '../components/SourceMark.vue'
import Stamp from '../components/Stamp.vue'
import { useRemote } from '../composables/useRemote'
import { getTrainingOptions, createTrainingJob } from '../api'
import { compatibleModels, validateTrainingParams } from '../utils/training-options'

const { data, loading, error, reload } = useRemote(getTrainingOptions)
const form = ref()
const router = useRouter()
const submitting = ref(false)
const params = reactive({})
const compatible = computed(() => compatibleModels(data.value, params.datasetId))
const selectedDataset = computed(() => data.value?.datasets.find(d => d.datasetId === params.datasetId))
const selectedModel = computed(() => data.value?.modelTypes.find(m => m.modelType === params.modelType))
const empty = computed(() => !!data.value && (!data.value.datasets.length || !data.value.modelTypes.length))
const numericFields = [
  { key: 'epochs', label: 'Epoch', hint: '每个 epoch 遍历一次训练集' },
  { key: 'batchSize', label: 'Batch Size', hint: '每次前向传播的样本数' },
  { key: 'learningRate', label: 'Learning Rate', hint: '初始学习率' },
  { key: 'seed', label: '随机种子', hint: '固定后结果可复现' },
]
const rules = computed(() => Object.fromEntries(
  ['datasetId', 'modelType', 'optimizer', 'scheduler', ...Object.keys(data.value?.constraints || {})].map(key => [key, [{
    validator: (_rule, _value, callback) => {
      const message = validateTrainingParams(params, data.value)[key]
      callback(message ? new Error(message) : undefined)
    }, trigger: 'change',
  }]]),
))
watch(data, options => {
  if (options) {
    Object.assign(params, options.defaults, { experimentName: '' })
    form.value?.clearValidate()
  }
})
function changeDataset() {
  if (!compatible.value.some(m => m.modelType === params.modelType)) params.modelType = compatible.value[0]?.modelType ?? ''
  form.value?.clearValidate()
}
async function validate() {
  try {
    await form.value.validate()
    ElMessage.info('参数校验通过，可提交真实训练任务。')
  } catch { ElMessage.warning('请检查训练参数') }
}
async function submit() {
  if (submitting.value) return
  submitting.value = true
  try {
    try { await form.value.validate() } catch { ElMessage.warning('请检查训练参数'); return }
    const job = await createTrainingJob({ ...params })
    ElMessage.success('训练任务已接收，正在跳转到监控页')
    router.push({ path: '/monitor', query: { job: job.id } })
  } catch (err) { ElMessage.error(err.message) }
  finally { submitting.value = false }
}
const range = key => {
  const rule = data.value?.constraints?.[key]
  return rule ? `${rule.min}–${rule.max}` : '—'
}
</script>

<template>
  <PageHeader title="模型训练" desc="参数、默认值与兼容关系由 Python 模型服务提供；提交后执行真实本地训练。">
    <template #actions><SourceMark kind="real" text="配置来自 Python" /></template>
  </PageHeader>

  <div class="page-body">
    <RemoteState :loading="loading" :error="error" :empty="empty" empty-title="没有可用的数据集或模型" @retry="reload">
      <div v-if="data && !empty" class="split is-narrow">
        <section class="panel">
          <div class="panel-head">
            <h2 class="panel-title">训练参数</h2>
            <span class="panel-meta">真实提交 · 本机 CPU</span>
          </div>
          <div class="panel-body">
            <el-form ref="form" :model="params" :rules="rules" label-position="top" :disabled="submitting">
              <div class="form-group">
                <span class="label">数据与结构</span>
                <div class="form-grid">
                  <el-form-item label="数据集" prop="datasetId">
                    <el-select v-model="params.datasetId" @change="changeDataset">
                      <el-option
                        v-for="d in data.datasets"
                        :key="d.datasetId"
                        :label="d.name + (d.availability === 'available' ? '' : '（本地数据不可用）')"
                        :value="d.datasetId"
                        :disabled="d.availability !== 'available'"
                      />
                    </el-select>
                  </el-form-item>
                  <el-form-item label="模型结构" prop="modelType">
                    <el-select v-model="params.modelType">
                      <el-option
                        v-for="m in data.modelTypes"
                        :key="m.modelType"
                        :label="m.name"
                        :value="m.modelType"
                        :disabled="!compatible.some(item => item.modelType === m.modelType)"
                      />
                    </el-select>
                  </el-form-item>
                </div>
                <p v-if="selectedModel" class="muted form-note">
                  {{ selectedModel.name }} 与 {{ selectedDataset?.name }} 兼容；可用组合共 {{ compatible.length }} 个。
                </p>
              </div>

              <div class="form-group">
                <span class="label">超参数与实验命名</span>
                <div class="form-grid">
                  <el-form-item v-for="field in numericFields" :key="field.key" :label="field.label" :prop="field.key">
                    <el-input-number
                      v-model="params[field.key]"
                      :min="data.constraints[field.key].min"
                      :max="data.constraints[field.key].max"
                      :precision="data.constraints[field.key].type === 'integer' ? 0 : undefined"
                      :step="field.key === 'learningRate' ? 0.001 : 1"
                      :controls="false"
                    />
                    <span class="field-hint">{{ field.hint }} · 范围 {{ range(field.key) }}</span>
                  </el-form-item>
                  <el-form-item label="优化器" prop="optimizer">
                    <el-select v-model="params.optimizer">
                      <el-option v-for="o in data.optimizers" :key="o" :label="o" :value="o" />
                    </el-select>
                  </el-form-item>
                  <el-form-item label="学习率调度器" prop="scheduler">
                    <el-select v-model="params.scheduler">
                      <el-option v-for="s in data.schedulers" :key="s" :label="s" :value="s" />
                    </el-select>
                  </el-form-item>
                  <el-form-item label="实验名称（可选）" prop="experimentName" class="form-wide">
                    <el-input v-model="params.experimentName" :maxlength="data.constraints.experimentName.maxLength" placeholder="留空则使用默认名称" />
                    <span class="field-hint">名称只用于展示；系统生成独立任务目录，重复名称不会覆盖原模型。</span>
                  </el-form-item>
                  <el-form-item v-if="data.constraints.modelName" label="模型名称（可选）" prop="modelName" class="form-wide">
                    <el-input v-model="params.modelName" :maxlength="data.constraints.modelName.maxLength" placeholder="例如 LeNet-EMNIST-v1" />
                    <div class="muted">用于模型列表和切换。允许英文字母、数字、下划线和连字符，以字母或数字开头。</div>
                  </el-form-item>
                </div>
              </div>
            </el-form>
          </div>
        </section>

        <aside class="stack training-summary">
          <section class="record">
            <div class="record-head">
              <div>
                <h2 class="record-title">本次配置</h2>
                <p class="record-sub">提交后不可修改，可随时取消</p>
              </div>
              <Stamp :state="submitting ? 'running' : 'idle'" :text="submitting ? '提交中' : '待提交'" />
            </div>
            <div class="record-body">
              <dl class="fields">
                <div><dt>数据集</dt><dd>{{ selectedDataset?.name || '未选择' }}</dd></div>
                <div><dt>模型结构</dt><dd>{{ selectedModel?.name || '未选择' }}</dd></div>
                <div><dt>Epoch</dt><dd class="mono">{{ params.epochs }}</dd></div>
                <div><dt>Batch Size</dt><dd class="mono">{{ params.batchSize }}</dd></div>
                <div><dt>Learning Rate</dt><dd class="mono">{{ params.learningRate }}</dd></div>
                <div><dt>优化器 / 调度器</dt><dd class="mono">{{ params.optimizer }} · {{ params.scheduler }}</dd></div>
                <div><dt>随机种子</dt><dd class="mono">{{ params.seed }}</dd></div>
                <div><dt>实验名称</dt><dd class="mono">{{ params.experimentName || '系统生成' }}</dd></div>
                <div><dt>模型名称</dt><dd class="mono">{{ params.modelName || selectedModel?.name || '默认' }}</dd></div>
              </dl>
            </div>
            <div class="record-foot is-column">
              <el-button type="primary" style="width: 100%" :loading="submitting" :disabled="!compatible.length || !data.onlineTrainingAvailable" @click="submit">
                启动训练
              </el-button>
              <div class="row is-between" style="width: 100%; margin-top: 8px">
                <button class="link-btn" type="button" @click="validate">仅校验参数</button>
                <span v-if="!data.onlineTrainingAvailable" class="muted">在线训练当前不可用</span>
              </div>
            </div>
          </section>

          <section v-if="selectedDataset" class="panel">
            <div class="panel-head">
              <h2 class="panel-title">数据集</h2>
              <span class="panel-meta"><SourceMark kind="real" :text="selectedDataset.availability === 'available' ? '本地可用' : '不可用'" /></span>
            </div>
            <div class="panel-body stack is-tight">
              <p class="prose">{{ selectedDataset.description || '未提供描述' }}</p>
              <dl class="fields">
                <div><dt>输入</dt><dd class="mono">{{ selectedDataset.inputShape.join(' × ') }}</dd></div>
                <div><dt>类别</dt><dd class="mono">{{ selectedDataset.numClasses }} 类</dd></div>
                <div><dt>划分</dt><dd class="mono">{{ selectedDataset.supportedSplits.join(' / ') }}</dd></div>
                <div><dt>版本</dt><dd class="mono">{{ selectedDataset.datasetVersion ?? '未记录' }}</dd></div>
              </dl>
              <p class="muted">
                归一化 mean={{ selectedDataset.normalization.mean.join(', ') }}，std={{ selectedDataset.normalization.std.join(', ') }}。
                训练可能持续数分钟，请按需要设置 Epoch。
              </p>
            </div>
          </section>
        </aside>
      </div>
    </RemoteState>
  </div>
</template>

<style scoped>
.form-group + .form-group {
  margin-top: 18px;
  padding-top: 20px;
  border-top: 1px solid var(--rule);
}

.form-group > .label {
  display: block;
  margin-bottom: 13px;
  font-family: var(--sans);
  font-size: 13px;
  font-weight: 700;
  letter-spacing: 0;
  color: var(--ink);
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}

.field-hint {
  display: block;
  margin-top: 2px;
  font-size: 11.5px;
  color: var(--ink-3);
}

.form-note {
  margin-top: 4px;
}

.form-wide {
  grid-column: 1 / -1;
}

.record-foot.is-column {
  flex-direction: column;
  align-items: stretch;
}

.training-summary .record-head {
  background: linear-gradient(115deg, #e9f0ff, #f7faff);
  border-radius: var(--card-radius) var(--card-radius) 0 0;
}

.training-summary .record-body { padding-block: 20px; }
.training-summary .record-foot > .el-button { height: 42px; }
.training-summary .fields dd { overflow-wrap: anywhere; }

@media (min-width: 1081px) {
  .training-summary {
    position: sticky;
    top: calc(var(--top-h) + 18px);
  }
}

@media (max-width: 480px) {
  .form-grid { grid-template-columns: 1fr; }
}
</style>

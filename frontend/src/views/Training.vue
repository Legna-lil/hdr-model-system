<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import RemoteState from '../components/RemoteState.vue'
import SourceMark from '../components/SourceMark.vue'
import LazySelect from '../components/LazySelect.vue'
import TrainingDatasetImport from '../components/TrainingDatasetImport.vue'
import { useRemote } from '../composables/useRemote'
import { getTrainingOptions, createTrainingJob, api } from '../api'
import { auth } from '../stores/auth.js'
import { compatibleModels, validateTrainingParams, validationStrategies } from '../utils/training-options'
import { resolveBaseModel } from '../utils/training-start'
import { datasetSampleCount } from '../utils/dataset-admin.js'

const { data, loading, error, reload } = useRemote(getTrainingOptions)
const { data: modelData } = useRemote(api.models)
const isAdmin = computed(() => auth.user.value?.role === 'ADMIN')
const form = ref()
const router = useRouter()
const submitting = ref(false)
const datasetImportOpen = ref(false)
const step = ref(0)
const startMode = ref('scratch')
const baseModelId = ref('')
const params = reactive({})
const compatible = computed(() => compatibleModels(data.value, params.datasetId))
const selectedDataset = computed(() => data.value?.datasets.find(d => d.datasetId === params.datasetId))
const isUploadedDataset = computed(() => selectedDataset.value?.source === 'upload')
const selectedModel = computed(() => data.value?.modelTypes.find(m => m.modelType === params.modelType))
const empty = computed(() => !!data.value && (!data.value.datasets.length || !data.value.modelTypes.length))

// Only models that still have a readable weight file can seed a new run.
const baseModels = computed(() => (modelData.value || []).filter(model => (model.weights || []).some(weight => weight.exists)))
// The chosen base model fixes the architecture; the dataset stays free, so a
// model trained on MNIST can continue on EMNIST (transfer fine-tuning).
const selectedBase = computed(() => baseModels.value.find(model => model.id === baseModelId.value) || null)
const baseInfo = computed(() => resolveBaseModel(selectedBase.value, data.value, params.datasetId))
const baseProblems = computed(() => baseInfo.value?.problems || [])
const baseReady = computed(() => !!baseInfo.value?.dataset && !!baseInfo.value?.modelType)
const datasetGroups = computed(() => [{
  options: (data.value?.datasets || []).map(dataset => {
    const unavailable = dataset.availability !== 'available'
    const reason = unavailable
      ? `（${dataset.reasons?.length ? dataset.reasons[0] : '本地数据不可用'}）`
      : ''
    return {
      value: dataset.datasetId,
      label: dataset.name + (dataset.source === 'upload' ? '（自定义）' : '') + reason,
      disabled: unavailable,
    }
  }),
}])
const modelTypeGroups = computed(() => [{
  options: (data.value?.modelTypes || []).map(model => ({
    value: model.modelType,
    label: model.name,
    disabled: !compatible.value.some(item => item.modelType === model.modelType),
  })),
}])
const baseGroups = computed(() => [{
  options: baseModels.value.map(model => ({
    value: model.id,
    label: `${model.name} · 来自 ${model.datasetId} · ${model.accuracy == null ? '未记录' : model.accuracy.toFixed(2) + '%'}${model.active ? '（在用）' : ''}`,
  })),
}])

watch(baseModels, models => {
  if (startMode.value === 'finetune' && !models.some(model => model.id === baseModelId.value)) {
    baseModelId.value = models.find(model => model.active)?.id || models[0]?.id || ''
  }
}, { immediate: true })

function applyBaseModel() {
  if (startMode.value !== 'finetune' || !baseInfo.value?.modelType) return
  params.modelType = baseInfo.value.modelType.modelType
  form.value?.clearValidate()
}

watch([baseModelId, baseInfo], applyBaseModel)

watch(startMode, mode => {
  if (mode === 'finetune') {
    if (!baseModels.value.some(model => model.id === baseModelId.value)) {
      baseModelId.value = baseModels.value.find(model => model.active)?.id || baseModels.value[0]?.id || ''
    }
    applyBaseModel()
    return
  }
  // Back to a fresh run: keep the current dataset/architecture when still valid.
  if (!data.value) return
  const available = data.value.datasets.some(d => d.datasetId === params.datasetId && d.availability === 'available')
  if (!available) params.datasetId = data.value.defaults.datasetId
  if (!compatibleModels(data.value, params.datasetId).some(m => m.modelType === params.modelType)) {
    params.modelType = compatibleModels(data.value, params.datasetId)[0]?.modelType || ''
  }
  form.value?.clearValidate()
})

const steps = [
  { label: '数据与模型', hint: '先选数据集；从零开始再选网络结构，微调则选一个基础模型，架构由它决定。' },
  { label: '超参数', hint: '设置训练轮数、批大小、学习率与优化策略。' },
  { label: '命名', hint: '为这次实验和产出的模型起名，方便之后查找。' },
  { label: '确认配置', hint: '核对一遍即将提交的参数，确认后开始真实训练。' },
]
const stepFields = [
  ['datasetId', 'modelType', 'validationStrategy'],
  ['epochs', 'batchSize', 'learningRate', 'seed', 'optimizer', 'scheduler'],
  ['experimentName', 'modelName'],
  [],
]
const numericFields = [
  { key: 'epochs', label: 'Epoch', hint: '每个 epoch 遍历一次训练集' },
  { key: 'batchSize', label: 'Batch Size', hint: '每次前向传播的样本数' },
  { key: 'learningRate', label: 'Learning Rate', hint: '初始学习率' },
  { key: 'seed', label: '随机种子', hint: '固定后结果可复现' },
]
const rules = computed(() => Object.fromEntries(
  ['datasetId', 'modelType', 'validationStrategy', 'optimizer', 'scheduler', ...Object.keys(data.value?.constraints || {})].map(key => [key, [{
    validator: (_rule, _value, callback) => {
      const message = validateTrainingParams(params, data.value)[key]
      callback(message ? new Error(message) : undefined)
    }, trigger: 'change',
  }]]),
))
watch(data, (options, previous) => {
  if (options && !previous) {
    Object.assign(params, options.defaults, {
      validationStrategy: options.defaults.validationStrategy ?? 'holdout_80_20',
      experimentName: '',
      modelName: '',
    })
    form.value?.clearValidate()
  }
})
function changeDataset() {
  if (!compatible.value.some(m => m.modelType === params.modelType)) params.modelType = compatible.value[0]?.modelType ?? ''
  form.value?.clearValidate()
}

async function selectImportedDataset(datasetId) {
  const options = await getTrainingOptions()
  if (!options.datasets.some(dataset => dataset.datasetId === datasetId && dataset.availability === 'available')) {
    throw new Error('已导入的数据集尚未出现在可用列表中')
  }
  data.value = options
  params.datasetId = datasetId
  if (startMode.value === 'scratch') changeDataset()
  ElMessage.success('数据集已导入并选中')
}

async function validateStep(index) {
  // Fine-tuning derives the architecture from the base model.
  const fields = stepFields[index]?.filter(key =>
    (key !== 'modelType' || startMode.value === 'scratch') &&
    (key !== 'validationStrategy' || isUploadedDataset.value))
  if (!fields?.length) return true
  try {
    await form.value.validateField(fields)
    return true
  } catch { return false }
}

async function next() {
  if (step.value === 0 && startMode.value === 'finetune') {
    if (!baseModels.value.length) { ElMessage.warning('还没有可微调的基础模型'); return }
    if (!baseModelId.value) { ElMessage.warning('请选择要微调的基础模型'); return }
    if (baseProblems.value.length) { ElMessage.warning(baseProblems.value[0]); return }
  }
  if (!await validateStep(step.value)) return
  step.value = Math.min(steps.length - 1, step.value + 1)
}

function prev() {
  step.value = Math.max(0, step.value - 1)
}

function goTo(index) {
  if (index < step.value) step.value = index
}

async function submit() {
  if (submitting.value) return
  const payload = { ...params }
  if (!isUploadedDataset.value) delete payload.validationStrategy
  if (startMode.value === 'finetune') {
    if (!baseModels.value.length) { ElMessage.warning('还没有可微调的基础模型'); step.value = 0; return }
    if (!baseReady.value || baseProblems.value.length) { ElMessage.warning(baseProblems.value[0] || '请选择可用的基础模型'); step.value = 0; return }
    payload.baseModelId = baseModelId.value
  }
  try { await form.value.validate() } catch { ElMessage.warning('请检查训练参数'); step.value = 0; return }
  submitting.value = true
  try {
    const job = await createTrainingJob(payload)
    ElMessage.success('训练任务已接收，正在跳转到训练监控')
    router.push({ path: '/monitor', query: { job: job.id } })
  } catch (err) { ElMessage.error(err.message) }
  finally { submitting.value = false }
}

const range = key => {
  const rule = data.value?.constraints?.[key]
  return rule ? `${rule.min}–${rule.max}` : '—'
}
const displayName = value => (value && String(value).trim() ? value : '系统生成')
</script>

<template>
  <div class="page-body">
    <TrainingDatasetImport v-model="datasetImportOpen" :select-dataset="selectImportedDataset" />
    <RemoteState :loading="loading" :error="error" :empty="empty" empty-title="没有可用的数据集或模型" @retry="reload">
      <template #empty>
        <el-button v-if="isAdmin" size="small" @click="datasetImportOpen = true">导入自定义数据集</el-button>
      </template>
      <div v-if="data && !empty" class="wizard">
        <ol class="wizard-steps" aria-label="训练设置步骤">
          <li
            v-for="(item, index) in steps"
            :key="item.label"
            class="wizard-step"
            :class="{ done: index < step, current: index === step }"
          >
            <button type="button" :disabled="index > step" :aria-current="index === step ? 'step' : undefined" @click="goTo(index)">
              <span class="step-bar" aria-hidden="true" />
              <span class="step-index mono">{{ index < step ? '✓' : String(index + 1).padStart(2, '0') }}</span>
              <span class="step-label">{{ item.label }}</span>
              <span class="step-state">{{ index < step ? '已完成' : index === step ? '进行中' : '待设置' }}</span>
            </button>
          </li>
        </ol>

        <section class="panel wizard-panel">
          <div class="panel-head">
            <div class="wizard-heading">
              <h2 class="panel-title">{{ steps[step].label }}</h2>
              <p class="muted wizard-hint">{{ steps[step].hint }}</p>
            </div>
            <span class="panel-meta">
              <SourceMark kind="real" text="配置来自 Python" />
              第 {{ step + 1 }} / {{ steps.length }} 步
            </span>
          </div>

          <div class="panel-body">
            <el-form ref="form" :model="params" :rules="rules" label-position="top" :disabled="submitting">
              <div v-show="step === 0" class="step-body">
                <section class="start-point" aria-label="训练起点">
                  <div class="row is-between">
                    <span class="label">训练起点</span>
                    <el-radio-group v-model="startMode" aria-label="训练起点">
                      <el-radio-button value="scratch">从零开始</el-radio-button>
                      <el-radio-button value="finetune">基于已有模型微调</el-radio-button>
                    </el-radio-group>
                  </div>
                  <p class="muted start-note">
                    {{ startMode === 'finetune'
                      ? '数据集照常选择；网络架构由所选基础模型决定，无需再选。'
                      : '从零开始训练一个新模型：先选数据集和网络结构。' }}
                  </p>
                </section>

                <div class="form-grid">
                  <el-form-item label="数据集" prop="datasetId">
                    <LazySelect v-model="params.datasetId" :groups="datasetGroups" @change="changeDataset" />
                    <el-button v-if="isAdmin" class="dataset-import-button" size="small" @click="datasetImportOpen = true">导入自定义数据集</el-button>
                    <span v-else class="field-hint">自定义数据集由管理员导入和维护；这里可以直接选用已可用的数据集训练或微调。</span>
                  </el-form-item>
                  <el-form-item v-if="startMode === 'scratch'" label="模型结构" prop="modelType">
                    <LazySelect v-model="params.modelType" :groups="modelTypeGroups" />
                  </el-form-item>
                  <el-form-item v-else label="基础模型">
                    <LazySelect
                      v-model="baseModelId"
                      placeholder="选择基础模型"
                      aria-label="基础模型"
                      :disabled="!baseModels.length"
                      :groups="baseGroups"
                    />
                    <span v-if="baseModels.length" class="field-hint">架构由该模型决定；数据集可以不同，例如用 MNIST 模型继续训练 EMNIST。</span>
                  </el-form-item>
                  <el-form-item v-if="isUploadedDataset" label="验证策略" prop="validationStrategy">
                    <el-select v-model="params.validationStrategy">
                      <el-option v-for="(label, strategy) in validationStrategies" :key="strategy" :label="label" :value="strategy" />
                    </el-select>
                    <span v-if="params.validationStrategy === 'cross_validation_5'" class="field-hint">每折独立训练和验证，最后使用全量图片训练模型。</span>
                  </el-form-item>
                </div>
                <p v-if="startMode === 'scratch' && selectedModel" class="muted step-note">
                  {{ selectedModel.name }} 与 {{ selectedDataset?.name }} 兼容；可用组合共 {{ compatible.length }} 个。
                </p>

                <template v-if="startMode === 'finetune'">
                  <dl v-if="selectedBase" class="fields start-derived">
                    <div><dt>模型架构</dt><dd class="mono">{{ selectedBase.architecture }}</dd></div>
                    <div><dt>来源数据集</dt><dd>{{ selectedBase.datasetId }}</dd></div>
                    <div><dt>历史最佳</dt><dd class="mono">{{ selectedBase.accuracy == null ? '未记录' : selectedBase.accuracy.toFixed(2) + '%' }}</dd></div>
                  </dl>
                  <p v-for="problem in baseProblems" :key="problem" class="start-warning">{{ problem }}</p>
                  <p v-if="!baseModels.length" class="start-warning">还没有带权重的模型可供微调，先完成一次训练。</p>
                </template>

                <section v-if="selectedDataset" class="dataset-brief" aria-label="数据集信息">
                  <div class="row is-between dataset-brief-head">
                    <h3 class="dataset-title">{{ selectedDataset.name }}</h3>
                    <SourceMark kind="real" :text="selectedDataset.availability === 'available' ? '本地可用' : '不可用'" />
                  </div>
                  <p class="prose">{{ selectedDataset.description || '未提供描述' }}</p>
                  <dl class="fields">
                    <div><dt>输入</dt><dd class="mono">{{ selectedDataset.inputShape.join(' × ') }}</dd></div>
                    <div><dt>类别</dt><dd class="mono">{{ selectedDataset.numClasses }} 类</dd></div>
                    <div v-if="!isUploadedDataset"><dt>划分</dt><dd class="mono">{{ selectedDataset.supportedSplits.join(' / ') }}</dd></div>
                    <div><dt>版本</dt><dd class="mono">{{ selectedDataset.datasetVersion ?? '未记录' }}</dd></div>
                    <div v-if="isUploadedDataset">
                      <dt>有效图片</dt>
                      <dd class="mono">{{ datasetSampleCount(selectedDataset) }} 张</dd>
                    </div>
                    <div><dt>归一化</dt><dd class="mono">mean {{ selectedDataset.normalization.mean.join(', ') }} · std {{ selectedDataset.normalization.std.join(', ') }}</dd></div>
                  </dl>
                </section>
              </div>

              <div v-show="step === 1" class="step-body">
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
                </div>
                <p class="muted step-note">训练可能持续数分钟；首次试用建议把 Epoch 设为 1。</p>
              </div>

              <div v-show="step === 2" class="step-body">
                <div class="form-grid">
                  <el-form-item label="实验名称（可选）" prop="experimentName">
                    <el-input v-model="params.experimentName" :maxlength="data.constraints.experimentName.maxLength" placeholder="例如 lenet_mnist_baseline" />
                    <span class="field-hint">留空则使用系统生成的名称；重复名称不会覆盖原实验。</span>
                  </el-form-item>
                  <el-form-item v-if="data.constraints.modelName" label="模型名称（可选）" prop="modelName">
                    <el-input v-model="params.modelName" :maxlength="data.constraints.modelName.maxLength" placeholder="例如 LeNet-EMNIST-v1" />
                    <span class="field-hint">用于模型列表和切换；字母、数字、下划线、连字符，字母或数字开头。</span>
                  </el-form-item>
                </div>
                <p class="muted step-note">命名只影响展示；系统仍会为这次训练生成独立的任务目录。</p>
              </div>

              <div v-show="step === 3" class="step-body">
                <dl class="fields summary-fields">
                  <div><dt>数据集</dt><dd>{{ selectedDataset?.name || '未选择' }}</dd></div>
                  <div v-if="isUploadedDataset"><dt>验证策略</dt><dd>{{ validationStrategies[params.validationStrategy] }}</dd></div>
                  <div><dt>模型结构</dt><dd>{{ selectedModel?.name || '未选择' }}</dd></div>
                  <div>
                    <dt>训练起点</dt>
                    <dd>{{ startMode === 'finetune' ? '基于 ' + (selectedBase?.name || '未选择') + ' 微调' : '从零开始' }}</dd>
                  </div>
                  <div><dt>Epoch</dt><dd class="mono">{{ params.epochs }}</dd></div>
                  <div><dt>Batch Size</dt><dd class="mono">{{ params.batchSize }}</dd></div>
                  <div><dt>Learning Rate</dt><dd class="mono">{{ params.learningRate }}</dd></div>
                  <div><dt>随机种子</dt><dd class="mono">{{ params.seed }}</dd></div>
                  <div><dt>优化器</dt><dd class="mono">{{ params.optimizer }}</dd></div>
                  <div><dt>学习率调度器</dt><dd class="mono">{{ params.scheduler }}</dd></div>
                  <div><dt>实验名称</dt><dd class="mono">{{ displayName(params.experimentName) }}</dd></div>
                  <div><dt>模型名称</dt><dd class="mono">{{ displayName(params.modelName) }}</dd></div>
                </dl>
                <div class="notice summary-notice">
                  <span class="notice-mark" style="background: var(--accent)" />
                  <div>
                    <b>提交后开始真实训练</b>
                    <p class="muted" style="margin-top: 2px">配置不可再修改；页面会自动跳到训练监控，可在那里查看进度或取消。</p>
                  </div>
                </div>
              </div>
            </el-form>
          </div>

          <div class="panel-foot wizard-actions">
            <el-button :disabled="step === 0 || submitting" @click="prev">上一步</el-button>
            <div class="row">
              <span v-if="!data.onlineTrainingAvailable" class="muted">在线训练当前不可用</span>
              <el-button v-if="step < steps.length - 1" type="primary" @click="next">下一步</el-button>
              <el-button
                v-else
                type="primary"
                :loading="submitting"
                :disabled="!compatible.length || !data.onlineTrainingAvailable"
                @click="submit"
              >启动训练</el-button>
            </div>
          </div>
        </section>
      </div>
    </RemoteState>
  </div>
</template>

<style scoped>
.wizard {
  display: grid;
  gap: 18px;
  width: 100%;
  max-width: 1040px;
  margin: 0 auto;
}

.wizard-steps {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.wizard-step button {
  display: grid;
  gap: 5px;
  width: 100%;
  padding: 0;
  border: 0;
  background: none;
  text-align: left;
  cursor: pointer;
}

.wizard-step button:disabled {
  cursor: default;
}

.step-bar {
  display: block;
  height: 4px;
  border-radius: 99px;
  background: var(--rule);
  transition: background 160ms ease;
}

.wizard-step.done .step-bar,
.wizard-step.current .step-bar {
  background: var(--accent);
}

.step-index {
  font-size: 11px;
  color: var(--ink-4);
}

.wizard-step.done .step-index,
.wizard-step.current .step-index {
  color: var(--accent-deep);
}

.step-label {
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink-3);
}

.wizard-step.done .step-label {
  color: var(--ink-2);
}

.wizard-step.current .step-label {
  color: var(--ink);
}

.wizard-step button:not(:disabled):hover .step-label {
  color: var(--accent-deep);
}

.step-state {
  font-size: 11px;
  color: var(--ink-4);
}

.wizard-step.current .step-state {
  color: var(--accent-deep);
}

.wizard-heading {
  display: grid;
  gap: 3px;
}

.wizard-hint {
  font-size: 12px;
}

.step-body {
  display: grid;
  gap: 6px;
  min-height: 300px;
  align-content: start;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 22px;
}

.field-hint {
  display: block;
  margin-top: 3px;
  font-size: 11.5px;
  color: var(--ink-3);
}

.dataset-import-button {
  margin-top: 6px;
}

.step-note {
  margin-top: 2px;
}

.start-point {
  display: grid;
  gap: 6px;
  margin-bottom: 4px;
}

.start-point .label {
  color: var(--ink-2);
}

.start-derived {
  margin-top: 2px;
}

.start-note {
  max-width: 70ch;
}

.start-warning {
  color: var(--warn);
  font-size: 12px;
}

.dataset-brief {
  display: grid;
  gap: 12px;
  margin-top: 14px;
  padding-top: 16px;
  border-top: 1px solid var(--rule);
}

.dataset-brief-head {
  align-items: center;
}

.dataset-title {
  font-size: 14px;
  font-weight: 700;
}

.summary-fields {
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px 24px;
}

.summary-notice {
  margin-top: 6px;
}

.wizard-actions {
  justify-content: space-between;
}

@media (max-width: 720px) {
  .wizard-steps {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    row-gap: 16px;
  }

  .form-grid,
  .summary-fields {
    grid-template-columns: minmax(0, 1fr);
  }

  .step-body {
    min-height: 0;
  }
}
</style>

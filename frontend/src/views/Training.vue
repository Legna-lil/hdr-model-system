<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import RemoteState from '../components/RemoteState.vue'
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
const empty = computed(() => !!data.value && (!data.value.datasets.length || !data.value.modelTypes.length))
const numericFields = [
  { key: 'epochs', label: 'Epoch' }, { key: 'batchSize', label: 'Batch Size' },
  { key: 'learningRate', label: 'Learning Rate' }, { key: 'seed', label: '随机种子' },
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
    Object.assign(params, options.defaults)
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
    ElMessage.success('训练任务已接收，请在监控页查看实际状态')
    router.push({ path:'/monitor', query:{job:job.id} })
  } catch (error) { ElMessage.error(error.message) }
  finally { submitting.value = false }
}
</script>

<template>
  <RemoteState :loading="loading" :error="error" :empty="empty" @retry="reload">
    <div v-if="data && !empty" class="two-columns">
      <section class="panel">
        <h3>训练参数配置</h3>
        <p class="muted">注册信息、默认值与约束由 Python 提供，提交后进行真实本地训练。</p>
        <el-form ref="form" :model="params" :rules="rules" label-position="top" :disabled="submitting">
          <el-form-item label="数据集" prop="datasetId">
            <el-select v-model="params.datasetId" @change="changeDataset">
              <el-option v-for="d in data.datasets" :key="d.datasetId" :label="d.name + (d.availability === 'available' ? '' : '（本地数据不可用）')" :value="d.datasetId" :disabled="d.availability !== 'available'" />
            </el-select>
          </el-form-item>
          <el-form-item label="模型类型" prop="modelType">
            <el-select v-model="params.modelType">
              <el-option v-for="m in data.modelTypes" :key="m.modelType" :label="m.name" :value="m.modelType" :disabled="!compatible.some(item => item.modelType === m.modelType)" />
            </el-select>
          </el-form-item>
          <el-form-item v-for="field in numericFields" :key="field.key" :label="field.label" :prop="field.key">
            <el-input-number v-model="params[field.key]" :min="data.constraints[field.key].min" :max="data.constraints[field.key].max" :precision="data.constraints[field.key].type === 'integer' ? 0 : 6" :step="field.key === 'learningRate' ? 0.001 : 1" />
          </el-form-item>
          <el-form-item label="优化器" prop="optimizer"><el-select v-model="params.optimizer"><el-option v-for="o in data.optimizers" :key="o" :label="o" :value="o" /></el-select></el-form-item>
          <el-form-item label="学习率调度器" prop="scheduler"><el-select v-model="params.scheduler"><el-option v-for="s in data.schedulers" :key="s" :label="s" :value="s" /></el-select></el-form-item>
          <el-form-item label="实验名称（可选）" prop="experimentName"><el-input v-model="params.experimentName" :maxlength="data.constraints.experimentName.maxLength" /></el-form-item>
          <el-button type="primary" :disabled="!compatible.length" @click="validate">校验参数</el-button>
          <el-button type="success" :loading="submitting" :disabled="!compatible.length || !data.onlineTrainingAvailable" @click="submit">启动训练</el-button>
        </el-form>
      </section>
      <section class="panel">
        <h3>当前训练能力</h3>
        <el-alert title="真实训练 · 本机 CPU 单任务运行" type="info" :closable="false" />
        <p>提交后读取已有本地数据并保存新模型，监控页每 2 秒刷新状态、曲线与日志。运行期间可申请取消；不自动下载数据或切换当前识别模型。</p>
        <p class="muted">实验名称用于展示，系统生成独立任务目录，重复名称不会覆盖原模型。训练可能持续数分钟，请按需要设置 Epoch。</p>
        <template v-if="selectedDataset">
          <p><strong>{{ selectedDataset.name }}</strong> · {{ selectedDataset.description }}</p>
          <p>输入：{{ selectedDataset.inputShape.join(' × ') }}（C × H × W）</p>
          <p>类别：{{ selectedDataset.numClasses }} · {{ selectedDataset.classNames.join(', ') }}</p>
          <p>归一化：mean={{ selectedDataset.normalization.mean.join(', ') }}，std={{ selectedDataset.normalization.std.join(', ') }}</p>
          <p>划分：{{ selectedDataset.supportedSplits.join(' / ') }}；版本：{{ selectedDataset.datasetVersion ?? '未记录' }}</p>
          <p>可用组合：{{ compatible.map(m => `${selectedDataset.name} + ${m.name}`).join('、') || '暂无可用组合' }}</p>
          <p v-for="pair in data.compatibility.filter(p => p.datasetId === params.datasetId && !p.compatible)" :key="pair.modelType" class="muted">{{ pair.modelType }}：{{ pair.reasons.join('、') }}</p>
        </template>
        <p class="muted">架构兼容只表示可以构建训练组合。MNIST 权重的表现不能直接推及其他数据集，跨数据集需要独立评估。</p>
      </section>
    </div>
  </RemoteState>
</template>

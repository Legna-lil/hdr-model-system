<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, activateModel, predictDigit } from '../api'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import PageHeader from '../components/PageHeader.vue'
import SourceMark from '../components/SourceMark.vue'
import AppIcon from '../components/AppIcon.vue'
import { validateUpload, imagePlacement } from '../utils/image-upload.js'

const canvas = ref(null)
const loading = ref(false)
const result = ref(null)
const error = ref('')
const imageInput = ref(null)
const importing = ref(false)
const uploaded = ref(false)
const sequence = ref(false)
const sequenceResult = ref(null)
const inputWidth = computed(() => sequence.value ? 960 : 320)
async function changeMode() {
  invalidate()
  await nextTick()
  context = canvas.value.getContext('2d')
  context.strokeStyle = '#12203a'; context.lineWidth = 18; context.lineCap = 'round'; context.lineJoin = 'round'
  clear()
}
const { data: models, loading: modelsLoading, error: modelsError, reload: reloadModels } = useRemote(api.models)
const currentModel = computed(() => models.value?.find(model => model.active))
const selectedModel = ref('')
const switching = ref(false)
function modelName(id) {
  return models.value?.find(model => model.id === id)?.name || '名称暂不可用'
}
async function switchModel() {
  const id = selectedModel.value
  const token = auth.getToken()
  if (!id || id === currentModel.value?.id || switching.value) return
  try {
    await ElMessageBox.confirm(`将当前账号的识别模型切换为 ${modelName(id)}？其他用户不受影响。`, '切换模型', {
      confirmButtonText: '确认切换', cancelButtonText: '取消',
    })
  } catch { return }
  if (token !== auth.getToken()) return
  switching.value = true
  try {
    await activateModel(id)
    invalidate()
    await reloadModels()
    selectedModel.value = ''
    ElMessage.success('当前账号的识别模型已切换')
  } catch (e) { ElMessage.error(e.message) }
  finally { switching.value = false }
}
let context, drawing = false, revision = 0, pending

function invalidate() {
  revision++
  pending?.abort()
  pending = null
  loading.value = false
  result.value = null
  sequenceResult.value = null
  error.value = ''
}
function clear() {
  invalidate()
  importing.value = false
  uploaded.value = false
  context.fillStyle = '#fff'
  context.fillRect(0, 0, inputWidth.value, 320)
  drawing = false
}
function point(e) {
  const rect = canvas.value.getBoundingClientRect()
  return [(e.clientX - rect.left) * inputWidth.value / rect.width, (e.clientY - rect.top) * 320 / rect.height]
}
function start(e) {
  if (uploaded.value || importing.value || switching.value) return
  if (!e.isPrimary || e.button !== 0) return
  invalidate()
  drawing = true
  canvas.value.setPointerCapture(e.pointerId)
  context.beginPath()
  const [x, y] = point(e)
  context.moveTo(x, y)
  context.lineTo(x + 0.01, y + 0.01)
  context.stroke()
}
function move(e) {
  if (!drawing) return
  context.lineTo(...point(e))
  context.stroke()
}
async function recognize() {
  if (importing.value || switching.value) return
  const pixels = context.getImageData(0, 0, inputWidth.value, 320).data
  let hasInk = false
  for (let i = 0; i < pixels.length; i += 4) {
    if (pixels[i] < 220 || pixels[i + 1] < 220 || pixels[i + 2] < 220) { hasInk = true; break }
  }
  if (!hasInk) { ElMessage.warning('请先在画布中书写一个数字'); return }
  invalidate()
  const current = revision
  const controller = new AbortController()
  pending = controller
  loading.value = true
  try {
    const blob = await new Promise(resolve => canvas.value.toBlob(resolve, 'image/png'))
    if (current !== revision) return
    if (!blob) throw new Error('无法生成画布图片，请重新书写')
    const prediction = await predictDigit(blob, controller.signal, sequence.value)
    if (current === revision) {
      sequenceResult.value = sequence.value ? prediction : null
      result.value = sequence.value ? { ...prediction.digits[0], historySaved: prediction.historySaved } : prediction
    }
  } catch (e) {
    if (current === revision) error.value = e.message
  } finally {
    if (current === revision) { loading.value = false; pending = null }
  }
}
async function selectImage(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  invalidate()
  const current = revision
  importing.value = true
  let bitmap
  try {
    validateUpload(file)
    bitmap = await createImageBitmap(file)
    imagePlacement(bitmap.width, bitmap.height)
    const scale = Math.min(inputWidth.value / bitmap.width, 320 / bitmap.height)
    const rect = { x: (inputWidth.value-bitmap.width*scale)/2, y: (320-bitmap.height*scale)/2, width: bitmap.width*scale, height: bitmap.height*scale }
    if (current !== revision) return
    context.fillStyle = '#fff'
    context.fillRect(0, 0, inputWidth.value, 320)
    context.drawImage(bitmap, rect.x, rect.y, rect.width, rect.height)
    uploaded.value = true
  } catch (e) {
    if (current === revision) error.value = e.message || '无法读取图片，请选择有效的 PNG/JPEG'
  } finally {
    bitmap?.close()
    if (current === revision) importing.value = false
  }
}
onMounted(() => {
  context = canvas.value.getContext('2d')
  context.strokeStyle = '#12203a'
  context.lineWidth = 18
  context.lineCap = 'round'
  context.lineJoin = 'round'
  clear()
})
onBeforeUnmount(invalidate)
</script>

<template>
  <PageHeader title="数字识别" desc="支持单数字或单行1–8位数字串，数字之间留空隙。上传PNG/JPEG（≤10 MB，宽高≤4096），建议白底深色笔迹。">
    <template #actions><SourceMark kind="real" text="真实模型推理" /></template>
  </PageHeader>

  <div class="page-body">
    <section class="panel" style="margin-bottom: 16px">
      <div class="panel-head">
        <h2 class="panel-title">识别模型</h2>
        <el-button link :disabled="switching || modelsLoading" @click="reloadModels">刷新模型</el-button>
      </div>
      <div class="panel-body">
        <p>当前模型：<span class="mono">{{ currentModel?.name || (modelsLoading ? '正在加载…' : '暂未获取') }}</span></p>
        <p v-if="modelsError" role="alert" style="color: var(--danger)">{{ modelsError }}</p>
        <div class="row" style="margin-top: 12px; flex-wrap: wrap; gap: 12px">
          <el-select v-model="selectedModel" aria-label="选择识别模型" placeholder="选择要切换的模型" style="width: min(100%, 420px)" :loading="modelsLoading" :disabled="switching || loading || importing">
            <el-option v-for="model in models || []" :key="model.id" :value="model.id" :label="`${model.name}${model.active ? '（当前）' : ''}`" />
          </el-select>
          <el-button type="primary" :loading="switching" :disabled="modelsLoading || !!modelsError || loading || importing || !selectedModel || selectedModel === currentModel?.id" @click="switchModel">切换模型</el-button>
        </div>
        <p class="muted" style="margin-top: 10px">仅切换当前账号的模型；切换成功后保留输入，清除旧识别结果。</p>
      </div>
    </section>
    <div class="split is-narrow">
      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">手写输入</h2>
          <el-radio-group v-model="sequence" :disabled="loading || switching || importing" @change="changeMode">
            <el-radio-button :value="false">单数字</el-radio-button><el-radio-button :value="true">数字串</el-radio-button>
          </el-radio-group>
          <span class="panel-meta mono">{{ sequence ? '1–8位，单行留空隙' : '画布 320 × 320' }}</span>
        </div>
        <div class="canvas-stage">
          <canvas
            ref="canvas"
            :width="inputWidth"
            height="320"
            aria-label="手写数字输入画布"
            @pointerdown="start"
            @pointermove="move"
            @pointerup="drawing = false"
            @pointercancel="drawing = false"
            @lostpointercapture="drawing = false"
          />
        </div>
        <div class="canvas-actions">
          <input ref="imageInput" type="file" accept="image/png,image/jpeg" hidden @change="selectImage" />
          <el-button :loading="importing" :disabled="switching" @click="imageInput.click()">上传图片</el-button>
          <el-button @click="clear">{{ uploaded ? '返回手写' : '清空画布' }}</el-button>
          <el-button type="primary" :loading="loading" :disabled="importing || switching" @click="recognize">
            {{ loading ? '正在识别' : '识别数字' }}
          </el-button>
        </div>
        <div class="panel-foot">
          <span>重新绘制或清空会取消等待并清除旧结果。</span>
          <span class="mono">图片仅用于本次推理</span>
        </div>
      </section>

      <section class="panel" :aria-busy="loading">
        <div class="panel-head">
          <h2 class="panel-title">识别结果</h2>
          <span v-if="result" class="panel-meta mono">{{ modelName(result.modelId) }}</span>
        </div>

        <div v-if="error" class="notice" role="alert" style="margin: 16px">
          <span class="notice-mark" />
          <div><b>识别失败</b><p class="muted" style="margin-top: 2px">{{ error }}</p></div>
        </div>

        <div v-else-if="loading" class="panel-body">
          <div class="loading-line" role="progressbar" aria-label="正在识别" />
          <p class="muted" style="margin-top: 14px">正在调用本地模型服务…</p>
        </div>

        <div v-else-if="result" class="panel-body">
          <el-alert v-if="result.historySaved === false" title="识别完成，但历史保存失败，请联系管理员查看后端日志。" type="warning" :closable="false" show-icon />
          <div v-if="sequenceResult">
            <h2>识别结果：{{ sequenceResult.text }}</h2>
            <p class="muted">点击各位查看概率（非整串置信度）</p>
            <el-button v-for="(digit,index) in sequenceResult.digits" :key="index" @click="result = { ...digit, historySaved: sequenceResult.historySaved }">第{{ index+1 }}位：{{ digit.prediction }} · {{ (digit.confidence*100).toFixed(1) }}%</el-button>
          </div>
          <div class="prediction">
            <span class="prediction-digit">{{ result.prediction }}</span>
            <div class="prediction-meta">
              <span>置信度</span>
              <b>{{ (result.confidence * 100).toFixed(2) }}%</b>
              <span>模型名称</span>
              <span class="mono">{{ modelName(result.modelId) }}</span>
            </div>
          </div>

          <div class="row is-between" style="margin-top: 14px">
            <span class="label">十类概率</span>
            <span class="mono muted">argmax = {{ result.prediction }}</span>
          </div>
          <div class="prob-list">
            <div
              v-for="(probability, digit) in result.probabilities"
              :key="digit"
              class="prob-row"
              :class="{ 'is-top': digit === result.prediction }"
            >
              <span class="k">{{ digit }}</span>
              <span class="prob-track"><i class="prob-fill" :style="{ width: Math.max(probability * 100, 0.4) + '%' }" /></span>
              <span class="v">{{ (probability * 100).toFixed(2) }}%</span>
            </div>
          </div>
          <p class="muted" style="margin-top: 14px">
            置信度是模型输出的分类概率，不代表结果一定正确；MNIST 测试准确率不等于网页手写识别准确率。
          </p>
        </div>

        <div v-else class="empty" style="padding: 40px 20px">
          <AppIcon name="recognition" :size="20" />
          <b style="margin-top: 6px">还没有识别结果</b>
          <p>在左侧画布写一个数字，然后点击「识别数字」。</p>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.canvas-stage canvas {
  width: min(480px, 100%);
  height: auto;
  aspect-ratio: auto;
}
</style>

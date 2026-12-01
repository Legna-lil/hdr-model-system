<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, activateModel, predictDigit, predictOrderedDigits, predictScatteredDigits, previewDigit, verifyRecognition } from '../api'
import { auth } from '../stores/auth.js'
import { useRemote } from '../composables/useRemote'
import { MAX_ORDERED_DIGITS, useOrderedRecognition } from '../composables/useOrderedRecognition.js'
import SourceMark from '../components/SourceMark.vue'
import AppIcon from '../components/AppIcon.vue'
import LazySelect from '../components/LazySelect.vue'
import { validateUpload, imagePlacement } from '../utils/image-upload.js'
import { paintOrderedStroke, renderOrderedDigit } from '../utils/ordered-ink.js'

const canvas = ref(null)
const loading = ref(false)
const result = ref(null)
const error = ref('')
const verdict = ref(null)
const verifying = ref(false)
const imageInput = ref(null)
const importing = ref(false)
const uploaded = ref(false)
const mode = ref('single')
const sequence = computed(() => mode.value === 'sequence')
const ordered = computed(() => mode.value === 'ordered')
const scattered = computed(() => mode.value === 'scattered')
const sequenceResult = ref(null)
const recordId = computed(() => sequenceResult.value?.recordId || result.value?.recordId || null)
const lowConfidence = computed(() => result.value?.confidence != null && result.value.confidence < 0.4)
const selectedDigitIndex = ref(0)
const eraser = ref(false)
const live = useOrderedRecognition(previewDigit, renderOrderedDigit)
const liveGroups = live.groups
const liveStroke = shallowRef(null)
const liveText = computed(() => liveGroups.value.map(group => (
  group.prediction?.prediction ?? (group.previewState === 'failed' ? '?' : '…')
)).join(''))
const previewFailed = computed(() => liveGroups.value.some(group => group.previewState === 'failed'))
let submissionId = null
let active = true
const inputWidth = computed(() => sequence.value ? 960 : 320)
async function changeMode() {
  invalidate()
  await nextTick()
  if (!active) return
  context = canvas.value.getContext('2d')
  clear()
}
const { data: models, loading: modelsLoading, error: modelsError, reload: reloadModels } = useRemote(api.models)
const modelGroups = computed(() => [{
  options: (models.value || []).map(model => ({
    value: model.id,
    label: `${model.name}${model.active ? '（当前）' : ''}`,
  })),
}])
const currentModel = computed(() => models.value?.find(model => model.active))
const canSwitchModel = computed(() => auth.user.value?.role === 'ADMIN')
const selectedModel = ref('')
const switching = ref(false)
function modelName(id) {
  return models.value?.find(model => model.id === id)?.name || '名称暂不可用'
}
async function switchModel() {
  const id = selectedModel.value
  const token = auth.getToken()
  if (!canSwitchModel.value || !id || id === currentModel.value?.id || switching.value) return
  try {
    await ElMessageBox.confirm(`将当前账号的识别模型切换为 ${modelName(id)}？其他用户不受影响。`, '切换模型', {
      confirmButtonText: '确认切换', cancelButtonText: '取消',
    })
  } catch { return }
  if (!active || !canSwitchModel.value || token !== auth.getToken() || loading.value || switching.value || liveStroke.value) return
  switching.value = true
  try {
    await activateModel(id)
    if (!active) return
    invalidate()
    submissionId = null
    live.restartPreviews()
    await reloadModels()
    if (!active) return
    selectedModel.value = ''
    ElMessage.success('当前账号的识别模型已切换')
  } catch (e) { if (active) ElMessage.error(e.message) }
  finally { switching.value = false }
}
let context, drawing = false, revision = 0, pending

// Pen and eraser share one brush: the eraser paints the canvas background white.
function applyBrush() {
  if (!context) return
  context.strokeStyle = eraser.value ? '#ffffff' : '#12203a'
  context.lineWidth = eraser.value ? 26 : 12
  context.lineCap = 'round'
  context.lineJoin = 'round'
}

function toggleEraser() {
  eraser.value = !eraser.value
  applyBrush()
}

function invalidate() {
  revision++
  pending?.abort()
  pending = null
  loading.value = false
  result.value = null
  sequenceResult.value = null
  selectedDigitIndex.value = 0
  error.value = ''
  verdict.value = null
}

async function judge(correct) {
  const id = recordId.value
  if (!id || verifying.value) return
  verifying.value = true
  try {
    await verifyRecognition(id, correct)
    if (recordId.value !== id) return
    verdict.value = correct ? 'correct' : 'wrong'
    ElMessage.success(correct ? '已记录：识别正确' : '已记录：识别错误')
  } catch (err) {
    if (recordId.value === id) ElMessage.error(err.message)
  } finally {
    verifying.value = false
  }
}

function showSequenceDigit(digit, index) {
  selectedDigitIndex.value = index
  result.value = { ...digit, historySaved: sequenceResult.value.historySaved }
}
function clear() {
  invalidate()
  live.reset()
  const interrupted = liveStroke.value
  liveStroke.value = null
  if (interrupted && canvas.value.hasPointerCapture(interrupted.pointerId)) canvas.value.releasePointerCapture(interrupted.pointerId)
  submissionId = null
  eraser.value = false
  applyBrush()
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
function orderedPoint(e) {
  return point(e).map(coordinate => Math.max(0, Math.min(320, coordinate)))
}
function start(e) {
  if (uploaded.value || importing.value || switching.value) return
  if (!e.isPrimary || e.button !== 0) return
  if (ordered.value) {
    if (loading.value || liveStroke.value) return
    e.preventDefault()
    canvas.value.setPointerCapture(e.pointerId)
    live.startStroke()
    liveStroke.value = { points: [orderedPoint(e)], start: e.timeStamp, pointerId: e.pointerId }
    paintOrderedStroke(context, liveStroke.value.points)
    return
  }
  invalidate()
  applyBrush()
  drawing = true
  canvas.value.setPointerCapture(e.pointerId)
  context.beginPath()
  const [x, y] = point(e)
  context.moveTo(x, y)
  context.lineTo(x + 0.01, y + 0.01)
  context.stroke()
}
function move(e) {
  if (ordered.value) {
    const stroke = liveStroke.value
    if (stroke?.pointerId !== e.pointerId) return
    const last = stroke.points.at(-1)
    const next = orderedPoint(e)
    if (next[0] === last[0] && next[1] === last[1]) return
    stroke.points.push(next)
    paintOrderedStroke(context, [last, next])
    return
  }
  if (!drawing) return
  context.lineTo(...point(e))
  context.stroke()
}
function redrawOrdered() {
  context.fillStyle = '#fff'
  context.fillRect(0, 0, 320, 320)
  for (const { strokes } of liveGroups.value) {
    for (const { points } of strokes) paintOrderedStroke(context, points)
  }
}
function endStroke(e, cancelled = false) {
  drawing = false
  const stroke = liveStroke.value
  if (!ordered.value || stroke?.pointerId !== e.pointerId) return
  if (!cancelled) move(e)
  liveStroke.value = null
  if (cancelled) {
    redrawOrdered()
    live.resume()
    return
  }
  if (!live.addStroke({ points: stroke.points, start: stroke.start, end: e.timeStamp })) {
    redrawOrdered()
    ElMessage.warning(`实时识别最多支持 ${MAX_ORDERED_DIGITS} 位数字`)
    return
  }
  submissionId = null
  invalidate()
}
function undoStroke() {
  if (loading.value || switching.value || liveStroke.value) return
  submissionId = null
  invalidate()
  live.undo()
  redrawOrdered()
}

function newSubmissionId() {
  if (crypto.randomUUID) return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const id = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('')
  return `${id.slice(0, 8)}-${id.slice(8, 12)}-${id.slice(12, 16)}-${id.slice(16, 20)}-${id.slice(20)}`
}
async function recognizeOrdered() {
  if (loading.value || switching.value || liveStroke.value || !liveGroups.value.length || sequenceResult.value?.historySaved) return
  invalidate()
  live.stopPreviews()
  const current = revision
  const controller = new AbortController()
  pending = controller
  loading.value = true
  try {
    submissionId ||= newSubmissionId()
    const files = await Promise.all(liveGroups.value.map(group => renderOrderedDigit(group.strokes)))
    if (current !== revision) return
    const prediction = await predictOrderedDigits(files, submissionId, controller.signal)
    if (current === revision) {
      sequenceResult.value = prediction
      showSequenceDigit(prediction.digits[0], 0)
    }
  } catch (e) {
    if (current === revision) {
      error.value = e.message
      live.flushPreviews()
    }
  } finally {
    if (current === revision) { loading.value = false; pending = null }
  }
}
async function recognize() {
  if (ordered.value) return recognizeOrdered()
  if (importing.value || switching.value || (scattered.value && drawing)) return
  const pixels = context.getImageData(0, 0, inputWidth.value, 320).data
  let hasInk = false
  for (let i = 0; i < pixels.length; i += 4) {
    if (pixels[i] < 220 || pixels[i + 1] < 220 || pixels[i + 2] < 220) { hasInk = true; break }
  }
  if (!hasInk) {
    ElMessage.warning(scattered.value ? '请先书写数字或上传图片' : '请先在画布中书写一个数字')
    return
  }
  invalidate()
  const current = revision
  const controller = new AbortController()
  pending = controller
  loading.value = true
  try {
    const blob = await new Promise(resolve => canvas.value.toBlob(resolve, 'image/png'))
    if (current !== revision) return
    if (!blob) throw new Error('无法生成画布图片，请重新书写')
    const prediction = scattered.value
      ? await predictScatteredDigits(blob, controller.signal)
      : await predictDigit(blob, controller.signal, sequence.value)
    if (current === revision) {
      if (sequence.value || scattered.value) {
        sequenceResult.value = prediction
        showSequenceDigit(prediction.digits[0], 0)
      } else {
        result.value = prediction
      }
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
  if (!file || ordered.value) return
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
  applyBrush()
  clear()
})
onBeforeUnmount(() => {
  active = false
  live.reset()
  invalidate()
})
</script>

<template>
  <div class="page-body">
    <section class="panel recognition-model" aria-labelledby="recognition-model-title">
      <div class="model-toolbar">
        <div class="model-current">
          <span class="recognition-icon"><AppIcon name="models" :size="20" /></span>
          <div>
            <h2 id="recognition-model-title" class="model-caption">当前识别模型</h2>
            <b class="mono">{{ currentModel?.name || (modelsLoading ? '正在加载…' : '暂未获取') }}</b>
          </div>
        </div>
        <div class="model-controls">
          <template v-if="canSwitchModel">
            <LazySelect v-model="selectedModel" aria-label="选择识别模型" placeholder="选择要切换的模型" :loading="modelsLoading" :disabled="switching || loading || importing || !!liveStroke" :groups="modelGroups" />
            <el-button :loading="switching" :disabled="modelsLoading || !!modelsError || loading || importing || !!liveStroke || !selectedModel || selectedModel === currentModel?.id" @click="switchModel">切换模型</el-button>
          </template>
          <el-button :disabled="switching || modelsLoading" aria-label="刷新模型" title="刷新模型" @click="reloadModels"><AppIcon name="refresh" :size="17" /></el-button>
        </div>
      </div>
      <p v-if="modelsError" class="model-error" role="alert">{{ modelsError }}</p>
    </section>
    <div class="split is-narrow">
      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">手写输入</h2>
          <el-radio-group v-model="mode" aria-label="识别模式" :disabled="loading || switching || importing || !!liveStroke" @change="changeMode">
            <el-radio-button value="single">单数字</el-radio-button>
            <el-radio-button value="sequence">数字串</el-radio-button>
            <el-radio-button value="ordered">实时数字串</el-radio-button>
            <el-radio-button value="scattered">散布识别</el-radio-button>
          </el-radio-group>
        </div>
        <div class="canvas-stage">
          <div class="canvas-frame" :class="{ 'is-square': !sequence }">
            <canvas
              ref="canvas"
              :width="inputWidth"
              height="320"
              :class="{ 'is-eraser': eraser }"
              aria-label="手写数字输入画布"
              @pointerdown="start"
              @pointermove="move"
              @pointerup="endStroke"
              @pointercancel="endStroke($event, true)"
              @lostpointercapture="endStroke($event, true)"
            />
            <svg v-if="scattered && sequenceResult" class="canvas-boxes" viewBox="0 0 320 320" preserveAspectRatio="none" aria-hidden="true">
              <g v-for="(digit, index) in sequenceResult.digits" :key="index" :class="{ 'is-selected': selectedDigitIndex === index }">
                <rect
                  :x="digit.box[0]"
                  :y="digit.box[1]"
                  :width="digit.box[2] - digit.box[0]"
                  :height="digit.box[3] - digit.box[1]"
                  vector-effect="non-scaling-stroke"
                />
                <text :x="digit.box[0] + 2" :y="Math.max(14, digit.box[1] - 4)">{{ index + 1 }}: {{ digit.prediction }}</text>
              </g>
            </svg>
          </div>
        </div>
        <div class="canvas-actions">
          <input ref="imageInput" type="file" accept="image/png,image/jpeg" hidden @change="selectImage" />
          <div class="canvas-secondary">
            <el-button v-if="!ordered" :loading="importing" :disabled="switching" @click="imageInput.click()">上传图片</el-button>
            <el-button :disabled="ordered && (loading || switching)" @click="clear">{{ uploaded ? '返回手写' : '清空画布' }}</el-button>
            <el-button v-if="ordered" :disabled="!liveGroups.length || !!liveStroke || loading || switching" @click="undoStroke">撤销上一笔</el-button>
            <el-button
              v-else
              :class="{ 'is-active': eraser }"
              :aria-pressed="eraser"
              :disabled="uploaded || switching || importing"
              title="橡皮擦（擦除后需要重新识别）"
              @click="toggleEraser"
            >
              <AppIcon name="eraser" :size="16" />
              橡皮擦
            </el-button>
          </div>
          <el-button v-if="ordered" type="primary" :loading="loading" :disabled="switching || !!liveStroke || !liveGroups.length || sequenceResult?.historySaved" @click="recognize">
            {{ loading ? '正在识别' : sequenceResult?.historySaved ? '已完成' : sequenceResult?.historySaved === false ? '重试保存' : '完成识别' }}
          </el-button>
          <el-button v-else type="primary" :loading="loading" :disabled="importing || switching" @click="recognize">
            {{ loading ? '正在识别' : '识别数字' }}
          </el-button>
        </div>
        <div v-if="ordered" class="panel-foot">
          <span>写完一位后短暂停顿，或在较远处写下一位。最多支持 {{ MAX_ORDERED_DIGITS }} 位。</span>
          <span>完成识别后保存历史</span>
        </div>
        <div v-else class="panel-foot">
          <span>{{ scattered ? '可在画布不同位置书写，点击识别后查看每位数字的检测框。' : '重新绘制或清空会取消等待并清除旧结果。' }}</span>
          <span class="mono">图片仅用于本次推理</span>
        </div>
      </section>

      <section class="panel" :aria-busy="loading">
        <div class="panel-head">
          <h2 class="panel-title">识别结果</h2>
          <span class="panel-meta">
            <SourceMark kind="real" text="真实模型推理" />
            <span v-if="result" class="mono">{{ modelName(result.modelId) }}</span>
          </span>
        </div>

        <div v-if="ordered && liveGroups.length && !result" class="panel-body">
          <div class="sequence-output" role="status" aria-live="polite">
            <span class="muted">实时预览</span>
            <b class="mono">{{ liveText }}</b>
            <p v-if="previewFailed" class="muted">问号表示该位预览失败。完成识别时会重新识别全部数字。</p>
            <p v-else-if="liveText.includes('…')" class="muted">省略号表示该位正在等待识别。</p>
          </div>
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
          <el-alert v-if="result.historySaved === false" :title="ordered ? '识别完成，历史保存失败。可点击「重试保存」。' : '识别完成，但历史保存失败，请联系管理员查看后端日志。'" type="warning" :closable="false" show-icon />
          <div v-if="sequenceResult" class="sequence-output">
            <span class="muted">{{ scattered ? '识别顺序（大致按行）' : '数字串' }}</span>
            <b class="mono">{{ sequenceResult.text }}</b>
            <p class="muted">选择数字位，查看该位的置信度和分类概率。</p>
            <div class="sequence-digits">
              <el-button
                v-for="(digit, index) in sequenceResult.digits"
                :key="index"
                :type="selectedDigitIndex === index ? 'primary' : 'default'"
                :aria-pressed="selectedDigitIndex === index"
                @click="showSequenceDigit(digit, index)"
              >第{{ index + 1 }}位 · {{ digit.prediction }}</el-button>
            </div>
          </div>
          <div class="prediction result-summary">
            <div class="result-gauge" :style="{ '--confidence': (result.confidence * 100) + '%' }">
              <span class="prediction-digit">{{ result.prediction }}</span>
            </div>
            <div class="prediction-meta">
              <span>置信度</span>
              <b>{{ (result.confidence * 100).toFixed(2) }}%</b>
            </div>
          </div>

          <el-alert
            v-if="lowConfidence"
            title="低置信度：低于 40%，本次识别可能不可靠"
            description="请核对书写内容，或使用下方「正确 / 错误」进行人工判定；该结果会计入低质样本统计。"
            type="warning"
            :closable="false"
            show-icon
            style="margin-top: 12px"
          />

          <div class="verdict-row">
            <div class="verdict-text">
              <b>识别结果是否正确？</b>
              <span class="muted">人工判定会计入统计分析</span>
            </div>
            <div class="verdict-actions">
              <el-button
                size="small"
                :type="verdict === 'correct' ? 'primary' : 'default'"
                :loading="verifying"
                :disabled="!recordId"
                @click="judge(true)"
              >正确</el-button>
              <el-button
                size="small"
                :type="verdict === 'wrong' ? 'danger' : 'default'"
                :loading="verifying"
                :disabled="!recordId"
                @click="judge(false)"
              >错误</el-button>
              <span v-if="verdict" class="verdict-state">已标记：{{ verdict === 'correct' ? '正确' : '错误' }}</span>
              <span v-else-if="!recordId" class="verdict-state">历史未保存，无法判定</span>
            </div>
          </div>

          <div class="row is-between" style="margin-top: 14px">
            <h3 class="prob-heading">分类概率</h3>
          </div>
          <div class="prob-list">
            <div
              v-for="(probability, digit) in result.probabilities"
              :key="digit"
              class="prob-row"
              :class="{ 'is-top': digit === result.prediction }"
            >
              <span class="k">{{ digit }}</span>
              <span class="prob-track"><i class="prob-fill" :style="{ width: (probability * 100) + '%' }" /></span>
              <span class="v">{{ (probability * 100).toFixed(2) }}%</span>
            </div>
          </div>
          <p class="muted" style="margin-top: 14px">
            置信度是模型输出的分类概率，不代表结果一定正确；MNIST 测试准确率不等于网页手写识别准确率。
          </p>
        </div>

        <div v-else-if="!ordered || !liveGroups.length" class="empty recognition-empty">
          <span class="recognition-icon"><AppIcon name="recognition" :size="28" /></span>
          <b>还没有识别结果</b>
          <p>{{ ordered ? '在画布上逐位书写，识别结果会在这里更新。' : '完成手写或上传图片后，点击「识别数字」。' }}</p>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.model-toolbar, .model-current, .model-controls, .canvas-secondary {
  display: flex;
  align-items: center;
}

.model-toolbar { justify-content: space-between; flex-wrap: wrap; gap: 14px; padding: 13px 18px; }
.model-current { gap: 11px; min-width: 0; overflow-wrap: anywhere; }
.model-caption { color: var(--ink-3); font-size: 12px; font-weight: 500; }
.model-current b { font-size: 14px; }
.model-controls { gap: 8px; flex-wrap: wrap; }
.model-controls .el-select { width: clamp(190px, 25vw, 320px); flex: 1 1 190px; }
.model-controls .el-button + .el-button, .sequence-digits .el-button + .el-button { margin-left: 0; }
.verdict-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 14px;
  padding: 10px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--control-radius);
  background: var(--inset);
}
.verdict-text { display: flex; flex-direction: column; gap: 2px; font-size: 12.5px; }
.verdict-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.verdict-actions .el-button + .el-button { margin-left: 0; }
.verdict-state { color: var(--ink-3); font-size: 11.5px; }
.model-error { padding: 0 18px 12px; color: var(--bad); }
.recognition-icon {
  display: grid;
  flex: none;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 11px;
  color: var(--accent-deep);
  background: var(--accent-soft);
}

.canvas-stage {
  padding: clamp(12px, 1.4vw, 20px);
  background-color: #f2f6ff;
  background-image: radial-gradient(circle, #c6d5ee 0.8px, transparent 1px);
  background-size: 15px 15px;
}

.canvas-frame {
  position: relative;
  width: min(480px, 100%);
}

.canvas-stage canvas {
  display: block;
  width: 100%;
  height: auto;
  aspect-ratio: auto;
  border-radius: 11px;
  box-shadow: 0 5px 20px #324d7814;
}

.canvas-stage canvas.is-eraser {
  cursor: cell;
}

.canvas-boxes {
  position: absolute;
  top: 1px;
  left: 1px;
  width: calc(100% - 2px);
  height: calc(100% - 2px);
  border-radius: 10px;
  pointer-events: none;
  color: #07546b;
}

.canvas-boxes rect { fill: none; stroke: currentColor; stroke-width: 1.5; }
.canvas-boxes .is-selected { color: #2144b3; }
.canvas-boxes .is-selected rect { stroke-width: 3; }
.canvas-boxes text { fill: currentColor; stroke: #fff; stroke-width: 3; paint-order: stroke; font-size: 13px; font-weight: 700; }

.canvas-secondary .el-button.is-active {
  color: var(--accent-deep);
  border-color: var(--accent);
  background: var(--accent-soft);
}

.canvas-secondary :deep(.icon) {
  margin-right: 6px;
}

.canvas-actions, .canvas-secondary { flex-wrap: wrap; }
.canvas-actions { padding: 14px 18px; }
.canvas-secondary { gap: 8px; }
.canvas-secondary .el-button + .el-button { margin-left: 0; }
.canvas-actions > .el-button { margin-left: auto; }

.recognition-empty {
  align-items: center;
  justify-content: center;
  min-height: 260px;
  margin: 16px;
  border: 1px dashed var(--rule-strong);
  border-radius: 12px;
  background: linear-gradient(#f7f9fe, #fff);
  text-align: center;
}

.recognition-empty .recognition-icon { width: 56px; height: 56px; margin-bottom: 5px; }
.recognition-empty b { font-size: 15px; }
.result-summary { align-items: center; margin-top: 12px; padding: 12px 16px; border: 0; border-radius: 12px; background: var(--inset); }
.result-gauge {
  display: grid;
  flex: none;
  place-items: center;
  width: 88px;
  height: 88px;
  border-radius: 50%;
  background: conic-gradient(var(--accent) var(--confidence), #dce6f8 0);
}

.result-gauge .prediction-digit {
  display: grid;
  place-items: center;
  width: 74px;
  height: 74px;
  border-radius: 50%;
  background: var(--paper);
  font-size: 44px;
}

.result-summary .prediction-meta { padding: 0; }
.result-summary .prediction-meta b { font-size: 22px; }
.sequence-output { display: grid; gap: 7px; margin-top: 10px; }
.sequence-output > b { font-size: 24px; letter-spacing: 0.08em; }
.sequence-digits { display: flex; gap: 6px; flex-wrap: wrap; }
.sequence-digits .el-button { height: 29px; padding: 0 8px; }
.prob-heading { font-size: 14px; }
.prob-track { height: 7px; border-radius: 9px; background: #eaf0fa; }
.prob-fill { border-radius: inherit; }

@media (min-width: 1081px) {
  .canvas-frame.is-square {
    width: min(480px, 100%, max(320px, calc(100dvh - 464px)));
  }
}

@media (max-width: 540px) {
  .recognition-empty { min-height: 150px; }
  .model-controls { width: 100%; }
  .model-controls .el-select { flex-basis: 100%; }
}
</style>

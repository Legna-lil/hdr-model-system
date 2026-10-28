<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { predictDigit } from '../api'

const canvas = ref(null)
const loading = ref(false)
const result = ref(null)
const error = ref('')
let context, drawing = false, revision = 0, pending

function invalidate() {
  revision++
  pending?.abort()
  pending = null
  loading.value = false
  result.value = null
  error.value = ''
}
function clear() {
  invalidate()
  context.fillStyle = '#fff'
  context.fillRect(0, 0, 320, 320)
  drawing = false
}
function point(e) {
  const rect = canvas.value.getBoundingClientRect()
  return [(e.clientX - rect.left) * 320 / rect.width, (e.clientY - rect.top) * 320 / rect.height]
}
function start(e) {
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
  const pixels = context.getImageData(0, 0, 320, 320).data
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
    const prediction = await predictDigit(blob, controller.signal)
    if (current === revision) result.value = prediction
  } catch (e) {
    if (current === revision) error.value = e.message
  } finally {
    if (current === revision) { loading.value = false; pending = null }
  }
}
onMounted(() => {
  context = canvas.value.getContext('2d')
  context.strokeStyle = '#17243d'
  context.lineWidth = 18
  context.lineCap = 'round'
  context.lineJoin = 'round'
  clear()
})
onBeforeUnmount(invalidate)
</script>

<template>
  <div class="two-columns">
    <section class="panel">
      <h3>手写输入</h3>
      <p class="muted">使用鼠标或触控笔书写一个数字（0–9），通过本地 LeNet 模型识别</p>
      <div class="canvas-wrap">
        <canvas ref="canvas" width="320" height="320" aria-label="手写数字输入画布"
          @pointerdown="start" @pointermove="move" @pointerup="drawing = false"
          @pointercancel="drawing = false" @lostpointercapture="drawing = false" />
      </div>
      <div class="canvas-actions">
        <el-button @click="clear">清空画布</el-button>
        <el-button type="primary" :loading="loading" @click="recognize">{{ loading ? '正在识别' : '识别数字' }}</el-button>
      </div>
      <p class="muted">清空或重新绘制会取消等待并清除旧结果。图片仅用于本次推理。</p>
    </section>
    <section class="panel" :aria-busy="loading">
      <div class="panel-head"><h3>识别结果</h3><el-tag type="success">真实模型推理</el-tag></div>
      <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />
      <div v-loading="loading" class="prediction-body">
        <template v-if="result">
          <div class="prediction-digit">{{ result.prediction }}</div>
          <el-descriptions :column="1" border>
            <el-descriptions-item label="置信度">{{ (result.confidence * 100).toFixed(2) }}%</el-descriptions-item>
            <el-descriptions-item label="模型标识">{{ result.modelId }}</el-descriptions-item>
          </el-descriptions>
          <h3 class="probability-title">分类概率</h3>
          <div v-for="(probability, digit) in result.probabilities" :key="digit" class="probability-row">
            <span>{{ digit }}</span>
            <el-progress :percentage="Number((probability * 100).toFixed(2))"
              :color="digit === result.prediction ? '#21b39a' : '#4676ed'" :stroke-width="10"
              :format="value => value.toFixed(2) + '%'" />
          </div>
        </template>
        <el-empty v-else :description="loading ? '正在调用本地模型服务' : '书写数字后点击识别'" />
      </div>
      <p class="muted">置信度为模型分类概率，不代表结果一定正确；MNIST 测试准确率不等于网页手写识别准确率。</p>
    </section>
  </div>
</template>

<style scoped>
.prediction-body { min-height: 260px; }
.prediction-digit { font-size: 76px; font-weight: 650; text-align: center; color: #4676ed; line-height: 1.5; }
.probability-title { margin-top: 24px; }
.probability-row { display: flex; gap: 14px; align-items: center; margin: 10px 0; }
.probability-row > span { width: 16px; }
.probability-row .el-progress { flex: 1; }
</style>

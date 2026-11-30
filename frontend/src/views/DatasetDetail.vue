<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteAdminDatasetImages,
  getAdminDatasetImages,
  listAdminDatasets,
  uploadAdminDatasetImages,
} from '../api'
import RemoteState from '../components/RemoteState.vue'
import AppIcon from '../components/AppIcon.vue'
import { formatBeijingTime } from '../utils/time.js'
import { clampPage, pageCount, splitModeText, datasetStatusText } from '../utils/dataset-admin.js'

const PAGE_SIZE = 30
const MAX_UPLOAD = 20
const number = new Intl.NumberFormat('zh-CN')
const digits = Array.from({ length: 10 }, (_, index) => index)
const splits = [
  { key: 'train', label: '训练集', desc: '参与权重更新' },
  { key: 'test', label: '测试集', desc: '留出用于每轮评估' },
]
const templateUrl = import.meta.env.BASE_URL + 'digit-28x28-sample.png'

const route = useRoute()
const router = useRouter()
const datasetId = computed(() => String(route.params.datasetId || ''))
const loading = ref(true)
const loadError = ref('')
const dataset = ref(null)
const split = ref('train')
const labelFilter = ref('all')
const page = ref(1)
const pageData = ref(null)
const imagesLoading = ref(false)
const imagesError = ref('')
const selectedNames = ref(new Set())
const uploadLabel = ref(0)
const uploading = ref(false)
const deleting = ref(false)
const fileInput = ref(null)
const specOpen = ref(false)
const statusOpen = ref(false)

const currentSplit = computed(() => splits.find(item => item.key === split.value) || splits[0])
const items = computed(() => pageData.value?.items || [])
const total = computed(() => pageData.value?.total || 0)
const lastPage = computed(() => pageCount(total.value, PAGE_SIZE))
const classCounts = computed(() => pageData.value?.classCounts || Array(10).fill(0))
const hasSelection = computed(() => selectedNames.value.size > 0)
const allSelected = computed(() => items.value.length > 0 && items.value.every(item => selectedNames.value.has(item.name)))
const busy = computed(() => uploading.value || deleting.value)

function goBack() {
  if (router.options.history.state.back) router.back()
  else router.push('/datasets')
}

function splitCount(key) {
  if (!dataset.value) return '0'
  return number.format(key === 'train' ? dataset.value.trainCount || 0 : dataset.value.validationCount || 0)
}

async function loadDataset() {
  loading.value = true
  loadError.value = ''
  try {
    const rows = await listAdminDatasets()
    dataset.value = (rows || []).find(row => row.datasetId === datasetId.value) || null
    if (!dataset.value) loadError.value = '数据集不存在或已被删除'
  } catch (err) {
    loadError.value = err.message
  } finally {
    loading.value = false
  }
}

async function refreshAll() {
  await loadDataset()
  if (dataset.value) await loadImages()
}

function isSelected(name) {
  return selectedNames.value.has(name)
}

function toggleSelection(name) {
  const next = new Set(selectedNames.value)
  if (next.has(name)) next.delete(name)
  else next.add(name)
  selectedNames.value = next
}

function toggleAll() {
  selectedNames.value = allSelected.value ? new Set() : new Set(items.value.map(item => item.name))
}

async function loadImages(retry = false) {
  const id = datasetId.value
  if (!id) return
  imagesLoading.value = true
  imagesError.value = ''
  try {
    const data = await getAdminDatasetImages(id, {
      split: split.value,
      page: page.value,
      size: PAGE_SIZE,
      label: labelFilter.value,
    })
    if (id !== datasetId.value) return
    const last = pageCount(data.total, PAGE_SIZE)
    if (page.value > last) {
      page.value = last
      if (!retry) {
        await loadImages(true)
        return
      }
    }
    pageData.value = data
    const names = new Set(data.items.map(item => item.name))
    selectedNames.value = new Set([...selectedNames.value].filter(name => names.has(name)))
  } catch (err) {
    if (id === datasetId.value) imagesError.value = err.message
  } finally {
    imagesLoading.value = false
  }
}

async function switchSplit(key) {
  if (split.value === key) return
  split.value = key
  page.value = 1
  selectedNames.value = new Set()
  await loadImages()
}

async function changeLabel(value) {
  labelFilter.value = value
  page.value = 1
  selectedNames.value = new Set()
  await loadImages()
}

async function changePage(next) {
  page.value = clampPage(next, total.value, PAGE_SIZE)
  selectedNames.value = new Set()
  await loadImages()
}

async function onFiles(event) {
  const files = Array.from(event.target.files || [])
  event.target.value = ''
  if (!files.length || busy.value) return
  if (files.length > MAX_UPLOAD) {
    ElMessage.warning(`一次最多添加 ${MAX_UPLOAD} 张图片`)
    return
  }
  const id = datasetId.value
  const label = uploadLabel.value
  uploading.value = true
  try {
    const result = await uploadAdminDatasetImages(id, { split: split.value, label, files })
    await loadDataset()
    const probe = await getAdminDatasetImages(id, { split: split.value, page: 1, size: 1, label: 'all' })
    labelFilter.value = 'all'
    page.value = pageCount(probe.total, PAGE_SIZE)
    await loadImages()
    const skipped = result.duplicates ? `，跳过 ${result.duplicates} 张重复图片` : ''
    ElMessage.success(`已添加 ${result.added} 张 label ${label} 的图片${skipped}`)
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    uploading.value = false
  }
}

async function removeImages(names) {
  const id = datasetId.value
  deleting.value = true
  try {
    await deleteAdminDatasetImages(id, split.value, names)
    await loadDataset()
    page.value = clampPage(page.value, Math.max(0, total.value - names.length), PAGE_SIZE)
    selectedNames.value = new Set()
    await loadImages()
    ElMessage.success(`已删除 ${names.length} 张图片`)
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    deleting.value = false
  }
}

async function removeOne(item) {
  if (busy.value) return
  try {
    await ElMessageBox.confirm(
      `删除 label ${item.label} 的这张图片？训练用的数据包会立即重建。`,
      '删除图片',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning', confirmButtonClass: 'el-button--danger' },
    )
  } catch { return }
  await removeImages([item.name])
}

async function removeSelected() {
  if (!hasSelection.value || busy.value) return
  const names = [...selectedNames.value]
  try {
    await ElMessageBox.confirm(
      `删除选中的 ${names.length} 张图片？训练用的数据包会立即重建。`,
      '删除所选图片',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning', confirmButtonClass: 'el-button--danger' },
    )
  } catch { return }
  await removeImages(names)
}

onMounted(async () => {
  await loadDataset()
  if (dataset.value) await loadImages()
})
</script>

<template>
  <div class="page-body dataset-page">
    <div class="page-toolbar">
      <el-button @click="goBack"><span aria-hidden="true">←</span> 返回数据集列表</el-button>
      <div class="toolbar-actions">
        <el-button @click="specOpen = true"><AppIcon name="info" :size="14" /> 格式说明</el-button>
        <el-button :loading="loading || imagesLoading" @click="refreshAll">刷新</el-button>
      </div>
    </div>

    <RemoteState :loading="loading" :error="loadError" :empty="false" empty-title="数据集不存在" @retry="loadDataset">
      <template v-if="dataset">
        <section class="panel summary-panel" aria-label="数据集概况">
          <div class="summary-row">
            <h2 class="summary-name">{{ dataset.name }}</h2>
            <span class="summary-id mono">{{ dataset.datasetId }}</span>
            <span class="status" :data-state="dataset.trainable ? 'done' : 'insufficient'">
              {{ datasetStatusText(dataset) }}
            </span>
            <span class="summary-split mono">{{ splitModeText(dataset.splitMode) }}</span>
          </div>
          <div class="summary-row is-meta">
            <span>训练集 <b class="mono">{{ splitCount('train') }}</b></span>
            <span>测试集 <b class="mono">{{ splitCount('test') }}</b></span>
            <span>共 <b class="mono">{{ number.format(dataset.imageCount || 0) }}</b> 张</span>
            <span>更新于 <b class="mono">{{ formatBeijingTime(dataset.updatedAt) }}</b></span>
            <button v-if="!dataset.trainable" type="button" class="reason-link" @click="statusOpen = true">
              暂不可用于训练 · 查看原因
            </button>
            <span v-else class="ready-note">可用于训练与微调</span>
          </div>
        </section>

        <section class="panel gallery" aria-label="数据集图片">
          <div class="gallery-head">
            <div class="portfolio" role="tablist" aria-label="数据集划分">
              <button
                v-for="item in splits"
                :key="item.key"
                class="portfolio-tile"
                :class="{ 'is-active': split === item.key }"
                type="button"
                role="tab"
                :aria-selected="split === item.key"
                @click="switchSplit(item.key)"
              >
                <span class="tile-label">{{ item.label }}</span>
                <b class="tile-value mono">{{ splitCount(item.key) }}</b>
                <span class="tile-desc">{{ item.desc }}</span>
              </button>
            </div>
            <div class="gallery-tools">
              <el-select
                :model-value="labelFilter"
                size="small"
                style="width: 110px"
                aria-label="按标签筛选图片"
                @update:model-value="changeLabel"
              >
                <el-option label="全部标签" value="all" />
                <el-option v-for="digit in digits" :key="digit" :label="'label: ' + digit" :value="String(digit)" />
              </el-select>
              <el-button size="small" :disabled="!items.length || busy" @click="toggleAll">
                {{ allSelected ? '取消全选' : '全选本页' }}
              </el-button>
              <el-button
                class="danger-button"
                size="small"
                :disabled="!hasSelection || busy"
                :loading="deleting"
                @click="removeSelected"
              >删除所选<span v-if="hasSelection" class="mono"> · {{ selectedNames.size }}</span></el-button>
              <span class="toolbar-divider" aria-hidden="true" />
              <el-select v-model="uploadLabel" size="small" style="width: 104px" aria-label="新图片的标签">
                <el-option v-for="digit in digits" :key="digit" :label="'label: ' + digit" :value="digit" />
              </el-select>
              <input
                ref="fileInput"
                class="visually-hidden"
                type="file"
                accept="image/png"
                multiple
                @change="onFiles"
              />
              <el-button type="primary" size="small" :loading="uploading" :disabled="busy" @click="fileInput?.click()">
                添加 28×28 图片
              </el-button>
            </div>
          </div>

          <ul class="label-legend" aria-label="当前划分的各类别数量">
            <li v-for="(count, digit) in classCounts" :key="digit">
              <span class="mono">{{ digit }}</span>
              <b class="mono">{{ count }}</b>
            </li>
          </ul>

          <div v-if="imagesError" class="notice image-notice" role="alert">
            <span class="notice-mark" />
            <div>
              <b>图片加载失败</b>
              <p class="muted" style="margin-top: 2px">{{ imagesError }}</p>
            </div>
            <span class="notice-actions"><el-button size="small" @click="loadImages()">重试</el-button></span>
          </div>

          <div v-if="imagesLoading" class="loading-line" role="progressbar" aria-label="加载图片" />

          <ul v-if="items.length" class="asset-grid" :aria-label="currentSplit.label + '图片'">
            <li
              v-for="item in items"
              :key="item.name"
              class="asset"
              :class="{ 'is-selected': isSelected(item.name) }"
            >
              <label class="asset-check">
                <input
                  type="checkbox"
                  :checked="isSelected(item.name)"
                  :aria-label="'选择 label ' + item.label + ' 的图片'"
                  @change="toggleSelection(item.name)"
                />
              </label>
              <button
                type="button"
                class="asset-figure"
                :aria-pressed="isSelected(item.name)"
                :title="item.name"
                @click="toggleSelection(item.name)"
              >
                <img :src="'data:image/png;base64,' + item.thumbnailBase64" alt="" width="56" height="56" loading="lazy" />
              </button>
              <div class="asset-foot">
                <span class="asset-label mono">label: {{ item.label }}</span>
                <button
                  type="button"
                  class="asset-remove"
                  :disabled="busy"
                  :aria-label="'删除 label ' + item.label + ' 的这张图片'"
                  @click="removeOne(item)"
                >删除</button>
              </div>
            </li>
          </ul>

          <div v-else-if="!imagesLoading && !imagesError" class="empty">
            <b>这个划分还没有图片</b>
            <p>选择标签后点击「添加 28×28 图片」，一次可选一张或多张 PNG。</p>
          </div>

          <div v-if="total > 0" class="pager">
            <el-button size="small" :disabled="page <= 1 || imagesLoading" @click="changePage(page - 1)">上一页</el-button>
            <span class="mono">第 {{ page }} / {{ lastPage }} 页 · 共 {{ number.format(total) }} 张</span>
            <el-button size="small" :disabled="page >= lastPage || imagesLoading" @click="changePage(page + 1)">下一页</el-button>
          </div>
        </section>
      </template>
    </RemoteState>

    <el-dialog v-model="specOpen" title="图片格式要求" width="min(560px, 92vw)" append-to-body>
      <div class="spec-body">
        <img class="spec-sample" :src="templateUrl" alt="28×28 灰度 PNG 示例" width="72" height="72" />
        <ul class="spec-list">
          <li><b>尺寸固定 28×28 像素</b>，系统不缩放、不裁剪；其他尺寸会被直接拒绝。</li>
          <li><b>8 位灰度 PNG</b>（.png，单帧）；白底黑字会自动反色，RGB/RGBA/JPEG 不接受。</li>
          <li><b>黑底白字、数字居中</b>，一张图只写一个数字，尽量占满画布，不要边框或多余笔画。</li>
          <li>导入 ZIP 时同样按此规格校验：每个文件都必须是 28×28 灰度 PNG。</li>
        </ul>
      </div>
      <template #footer>
        <a class="mono spec-download" :href="templateUrl" download>下载 28×28 示例 PNG</a>
        <el-button type="primary" @click="specOpen = false">知道了</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="statusOpen" title="训练条件" width="min(460px, 92vw)" append-to-body>
      <p class="spec-lead">满足以下全部条件后，数据集才会出现在训练与微调的选项里：</p>
      <ul class="spec-list">
        <li>至少 20 张图片，且 0–9 每个数字都有样本；</li>
        <li>训练集覆盖十类，测试集非空；</li>
        <li>所有图片都是 28×28 灰度 PNG。</li>
      </ul>
      <p v-if="dataset?.reasons?.length" class="spec-lead">当前未满足：</p>
      <ul v-if="dataset?.reasons?.length" class="spec-list is-warn">
        <li v-for="reason in dataset.reasons" :key="reason">{{ reason }}</li>
      </ul>
      <template #footer>
        <el-button type="primary" @click="statusOpen = false">知道了</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}

.summary-panel {
  display: grid;
  gap: 6px;
  padding: 12px 16px;
}

.summary-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  min-height: 20px;
}

.summary-name {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  color: var(--ink);
}

.summary-id {
  color: var(--ink-4);
  font-size: 10.5px;
}

.summary-split {
  color: var(--ink-3);
  font-size: 11px;
}

.summary-row.is-meta {
  color: var(--ink-3);
  font-size: 12px;
}

.summary-row.is-meta b {
  color: var(--ink);
  font-weight: 600;
}

.reason-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--warn);
  font: inherit;
  text-decoration: underline;
  text-underline-offset: 2px;
  cursor: pointer;
}

.ready-note {
  color: var(--ok);
}

.status[data-state='insufficient']::before {
  background: var(--warn);
}

.gallery {
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.gallery-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px 14px;
  flex-wrap: wrap;
  padding: 12px 16px 0;
}

.portfolio {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.portfolio-tile {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 8px 13px;
  border: 1px solid var(--rule);
  border-radius: var(--control-radius);
  background: var(--paper);
  color: var(--ink-3);
  cursor: pointer;
  transition: border-color 140ms ease, background 140ms ease, box-shadow 140ms ease;
}

.portfolio-tile:hover {
  border-color: var(--rule-strong);
}

.portfolio-tile.is-active {
  border-color: var(--accent);
  background: #f7faff;
  box-shadow: 0 0 0 1px var(--accent);
}

.portfolio-tile:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}

.tile-label {
  font-size: 13px;
  font-weight: 700;
  color: var(--ink-2);
}

.portfolio-tile.is-active .tile-label {
  color: var(--ink);
}

.tile-value {
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.tile-desc {
  font-size: 11px;
  color: var(--ink-3);
}

.gallery-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.toolbar-divider {
  width: 1px;
  height: 20px;
  background: var(--rule);
  margin: 0 2px;
}

.danger-button:not(.is-disabled) {
  color: var(--bad);
}

.danger-button:not(.is-disabled):hover {
  color: var(--bad);
  border-color: var(--bad);
  background: #fdf4f3;
}

.label-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin: 0;
  padding: 8px 16px 0;
  list-style: none;
}

.label-legend li {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 1px 7px;
  border: 1px solid var(--rule);
  border-radius: 999px;
  background: var(--inset);
  font-size: 10.5px;
  color: var(--ink-3);
}

.label-legend b {
  color: var(--ink);
  font-weight: 600;
}

.asset-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(104px, 1fr));
  gap: 10px;
  margin: 0;
  padding: 12px 16px 0;
  list-style: none;
}

.asset {
  position: relative;
  display: grid;
  gap: 4px;
  padding: 8px;
  border: 1px solid var(--rule);
  border-radius: var(--control-radius);
  background: var(--inset);
  transition: border-color 140ms ease, background 140ms ease, box-shadow 140ms ease;
}

.asset:hover {
  border-color: var(--rule-strong);
  background: var(--paper);
}

.asset.is-selected {
  border-color: var(--accent);
  background: #f7faff;
  box-shadow: 0 0 0 1px var(--accent);
}

.asset-check {
  position: absolute;
  top: 5px;
  left: 5px;
  display: inline-flex;
  padding: 2px;
  background: var(--paper);
  border: 1px solid var(--rule);
  border-radius: 4px;
  z-index: 1;
}

.asset-check input {
  margin: 0;
  accent-color: var(--accent);
  cursor: pointer;
}

.asset-figure {
  display: grid;
  place-items: center;
  width: 100%;
  padding: 0;
  border: 0;
  background: transparent;
  cursor: pointer;
}

.asset-figure img {
  display: block;
  width: 100%;
  max-width: 64px;
  height: auto;
  aspect-ratio: 1;
  object-fit: contain;
  background: #101820;
  border: 1px solid var(--rule);
  border-radius: 4px;
  image-rendering: pixelated;
}

.asset-figure:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
  border-radius: 6px;
}

.asset-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
}

.asset-label {
  font-size: 10px;
  color: var(--ink-2);
  white-space: nowrap;
}

.asset-remove {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--ink-3);
  font: inherit;
  font-size: 10px;
  cursor: pointer;
  text-decoration: underline;
  text-underline-offset: 2px;
}

.asset-remove:hover:not(:disabled) {
  color: var(--bad);
}

.asset-remove:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.image-notice {
  margin: 10px 16px 0;
}

.pager {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  padding: 10px 16px 12px;
  color: var(--ink-3);
  font-size: 11.5px;
  margin-top: auto;
}

.visually-hidden {
  position: absolute;
  width: 1px;
  height: 1px;
  margin: -1px;
  padding: 0;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
  border: 0;
}

.spec-body {
  display: flex;
  align-items: flex-start;
  gap: 16px;
}

.spec-sample {
  flex: none;
  width: 72px;
  height: 72px;
  padding: 6px;
  border: 1px solid var(--rule);
  border-radius: var(--control-radius);
  background: #101820;
  image-rendering: pixelated;
}

.spec-list {
  display: grid;
  gap: 6px;
  margin: 0;
  padding-left: 18px;
  color: var(--ink-2);
  font-size: 12.5px;
  line-height: 1.65;
}

.spec-list b {
  color: var(--ink);
  font-weight: 600;
}

.spec-list.is-warn li::marker {
  color: var(--warn);
}

.spec-lead {
  margin: 0 0 8px;
  color: var(--ink-2);
  font-size: 12.5px;
}

.spec-download {
  margin-right: auto;
  color: var(--accent-deep);
  font-size: 11.5px;
  text-underline-offset: 3px;
}

@media (max-width: 720px) {
  .gallery-head {
    padding: 10px 12px 0;
  }

  .asset-grid {
    padding: 10px 12px 0;
    grid-template-columns: repeat(auto-fill, minmax(88px, 1fr));
  }

  .label-legend {
    padding: 8px 12px 0;
  }

  .pager {
    padding: 10px 12px 12px;
  }
}
</style>

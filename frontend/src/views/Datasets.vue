<script setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { createAdminDataset, listAdminDatasets } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import SourceMark from '../components/SourceMark.vue'
import TrainingDatasetImport from '../components/TrainingDatasetImport.vue'
import { formatBeijingTime } from '../utils/time.js'
import { datasetStatusText } from '../utils/dataset-admin.js'

const router = useRouter()
const number = new Intl.NumberFormat('zh-CN')
const { data: datasets, loading, error, reload } = useRemote(listAdminDatasets)
const createOpen = ref(false)
const createName = ref('')
const creating = ref(false)
const importOpen = ref(false)

const rows = computed(() => datasets.value || [])

function splitCount(dataset, key) {
  return number.format(key === 'train' ? dataset.trainCount || 0 : dataset.validationCount || 0)
}

async function afterImport(datasetId) {
  await reload()
  ElMessage.success('数据集已导入')
  if (datasetId) await router.push('/datasets/' + datasetId)
}

async function createDataset() {
  const name = createName.value.trim()
  if (!name) {
    ElMessage.warning('请输入数据集名称')
    return
  }
  if (creating.value) return
  creating.value = true
  try {
    const created = await createAdminDataset(name)
    createOpen.value = false
    createName.value = ''
    await reload()
    if (created?.datasetId) await router.push('/datasets/' + created.datasetId)
    ElMessage.success('数据集已创建，可以开始添加图片')
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    creating.value = false
  }
}
</script>

<template>
  <div class="page-body">
    <div class="page-toolbar">
      <span class="toolbar-note">图片规格：28×28 灰度 PNG（黑底白字）· 只显示自定义数据集</span>
      <el-button @click="importOpen = true">导入 ZIP</el-button>
      <el-button type="primary" @click="createOpen = true">新建数据集</el-button>
      <el-button :loading="loading" @click="reload">刷新列表</el-button>
    </div>

    <TrainingDatasetImport v-model="importOpen" :select-dataset="afterImport" />

    <RemoteState
      :loading="loading"
      :error="error"
      :empty="rows.length === 0"
      empty-title="还没有自定义数据集"
      empty-text="可以从模型训练页或本页「导入 ZIP」导入 28×28 规格的 ZIP，也可以「新建数据集」后逐张添加图片。"
      @retry="reload"
    >
      <section class="panel" aria-label="自定义数据集列表">
        <div class="panel-head">
          <h2 class="panel-title">自定义数据集</h2>
          <span class="panel-meta">
            <SourceMark kind="real" text="本地目录存储" />
            <span class="mono">{{ number.format(rows.length) }} 个数据集</span>
          </span>
        </div>
        <div class="table-frame">
          <table class="grid">
            <thead>
              <tr>
                <th>数据集名称</th>
                <th class="is-number">训练集</th>
                <th class="is-number">测试集</th>
                <th class="is-number">图片总数</th>
                <th>训练状态</th>
                <th>更新时间</th>
                <th style="text-align: right">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.datasetId">
                <td>
                  <span class="dataset-name">{{ row.name }}</span>
                  <span class="dataset-id mono">{{ row.datasetId }}</span>
                </td>
                <td class="mono is-number">{{ splitCount(row, 'train') }}</td>
                <td class="mono is-number">{{ splitCount(row, 'test') }}</td>
                <td class="mono is-number">{{ number.format(row.imageCount || 0) }}</td>
                <td>
                  <span
                    class="status"
                    :data-state="row.trainable ? 'done' : 'insufficient'"
                    :title="row.reasons?.join('；') || ''"
                  >{{ datasetStatusText(row) }}</span>
                </td>
                <td class="mono">{{ formatBeijingTime(row.updatedAt) }}</td>
                <td style="text-align: right">
                  <el-button link @click="router.push('/datasets/' + row.datasetId)">详情</el-button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="panel-foot">
          <span>满足 20 张、0–9 齐全、训练集覆盖十类且测试集非空后，才可在训练与微调中选用。</span>
          <span class="mono">storage · images/&lt;split&gt;/&lt;0–9&gt;</span>
        </div>
      </section>
    </RemoteState>

    <el-dialog v-model="createOpen" title="新建自定义数据集" width="min(460px, 92vw)" append-to-body>
      <p class="muted create-note">
        创建后数据集为空，进入详情逐张或批量添加 28×28 灰度 PNG；至少 20 张、覆盖 0–9 后才能用于训练。
      </p>
      <el-form label-position="top" @submit.prevent="createDataset">
        <el-form-item label="数据集名称">
          <el-input
            v-model="createName"
            maxlength="64"
            show-word-limit
            placeholder="例如：课堂演示数字"
            :disabled="creating"
            @keyup.enter="createDataset"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="creating" @click="createOpen = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="createDataset">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.dataset-name {
  display: block;
  color: var(--ink);
  font-weight: 600;
}

.dataset-id {
  display: block;
  margin-top: 2px;
  color: var(--ink-4);
  font-size: 10.5px;
  letter-spacing: 0.01em;
}

.is-number {
  white-space: nowrap;
}

.status[data-state='insufficient']::before {
  background: var(--warn);
}

.create-note {
  margin-bottom: 14px;
  line-height: 1.65;
}
</style>

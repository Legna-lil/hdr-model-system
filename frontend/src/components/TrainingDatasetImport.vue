<script setup>
import { computed, ref, watch } from 'vue'
import { uploadTrainingDataset } from '../api'

const props = defineProps({ selectDataset: { type: Function, default: null } })
const visible = defineModel({ type: Boolean, required: true })
const name = ref('')
const file = ref(null)
const preview = ref(null)
const savedDatasetId = ref('')
const pending = ref('')
const error = ref('')
const templateUrl = import.meta.env.BASE_URL + 'digit-dataset-template.zip'
const samples = computed(() => new Map(preview.value?.previews.map(sample => [sample.label, sample.pngBase64])))

watch([name, file], () => {
  preview.value = null
  error.value = ''
})
watch(visible, open => {
  if (open && !savedDatasetId.value) {
    name.value = ''
    file.value = null
    preview.value = null
    error.value = ''
  }
})

async function preflight() {
  if (pending.value || savedDatasetId.value) return
  preview.value = null
  error.value = ''
  pending.value = 'preflight'
  try {
    preview.value = await uploadTrainingDataset(file.value, name.value, true)
  } catch (err) {
    error.value = err.message
  } finally {
    pending.value = ''
  }
}

async function saveAndSelect() {
  if (pending.value || !preview.value) return
  error.value = ''
  try {
    if (!savedDatasetId.value) {
      pending.value = 'import'
      const result = await uploadTrainingDataset(file.value, name.value, false)
      if (!result?.datasetId) throw new Error('未收到已导入的数据集编号，请重试')
      preview.value = result
      savedDatasetId.value = result.datasetId
    }
    if (props.selectDataset) {
      pending.value = 'refresh'
      await props.selectDataset(savedDatasetId.value)
    }
    savedDatasetId.value = ''
    visible.value = false
  } catch (err) {
    error.value = err.message
  } finally {
    pending.value = ''
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    title="导入自定义数据集"
    width="min(640px, 94vw)"
    append-to-body
    destroy-on-close
    :show-close="!pending"
    :close-on-click-modal="!pending"
    :close-on-press-escape="!pending"
  >
    <form v-if="!savedDatasetId" id="training-dataset-import" class="dataset-import" @submit.prevent="preflight">
      <div class="dataset-rules">
        <p>ZIP 最大 10 MiB。可在顶层放 <code>train/</code> 与 <code>test/</code>，各自下面再放 0–9 分类目录；也可以只放 0–9，由系统按每类约 8/2 自动划分（只有一张的类别留在训练集）。</p>
        <p>每张图片必须是 <b>28×28 像素的 8 位灰度 PNG</b>（黑底白字，白底黑字会自动反色），系统不缩放、不裁剪；尺寸或格式不符会整批拒绝。</p>
        <p>至少 20 张有效且不重复的图片，0–9 每个数字至少 1 张；显式划分时训练集要覆盖 0–9，测试集不能为空。</p>
        <a :href="templateUrl" download>下载 ZIP 目录模板</a>
      </div>
      <label class="dataset-input" for="training-dataset-name">
        <span>数据集名称</span>
        <input
          id="training-dataset-name"
          v-model="name"
          type="text"
          maxlength="64"
          placeholder="输入 1–64 个字符"
          :disabled="!!pending"
        />
      </label>
      <label class="dataset-input" for="training-dataset-zip">
        <span>ZIP 文件</span>
        <input
          id="training-dataset-zip"
          type="file"
          accept=".zip,application/zip"
          :disabled="!!pending"
          @change="file = $event.target.files[0] || null"
        />
      </label>
    </form>

    <p v-if="error" class="dataset-error" role="alert">
      <strong v-if="savedDatasetId">数据集已导入，列表刷新失败。</strong>
      {{ error }}
    </p>
    <section v-if="preview" class="dataset-preview" :aria-label="savedDatasetId ? '导入结果' : '数据集预检结果'" aria-live="polite">
      <h3>{{ savedDatasetId ? '导入结果' : '预检通过' }}</h3>
      <dl class="dataset-totals">
        <div><dt>训练集</dt><dd>{{ preview.trainCount }} 张</dd></div>
        <div><dt>测试集</dt><dd>{{ preview.validationCount }} 张</dd></div>
        <div><dt>去除重复</dt><dd>{{ preview.duplicateCount }} 张</dd></div>
      </dl>
      <ul class="dataset-samples" aria-label="各类别数量和样本">
        <li v-for="(count, digit) in preview.classCounts" :key="digit">
          <span class="mono">{{ digit }} · {{ count }} 张</span>
          <img
            v-if="samples.has(digit)"
            :src="'data:image/png;base64,' + samples.get(digit)"
            :alt="'数字 ' + digit + ' 的样本'"
            width="40"
            height="40"
          />
        </li>
      </ul>
    </section>
    <template #footer>
      <el-button :disabled="!!pending" @click="visible = false">{{ savedDatasetId ? '关闭' : '取消' }}</el-button>
      <el-button
        v-if="!savedDatasetId"
        native-type="submit"
        form="training-dataset-import"
        :type="preview ? 'default' : 'primary'"
        :loading="pending === 'preflight'"
        :disabled="!!pending"
      >预检 ZIP</el-button>
      <el-button
        v-if="preview"
        type="primary"
        :loading="pending === 'import' || pending === 'refresh'"
        :disabled="!!pending"
        @click="saveAndSelect"
      >{{ savedDatasetId ? '重试刷新列表' : '确认导入' }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.dataset-import,
.dataset-preview {
  display: grid;
  gap: 12px;
}

.dataset-rules {
  padding: 12px;
  background: var(--inset);
  border-radius: var(--control-radius);
}

.dataset-rules a {
  display: inline-block;
  margin-top: 6px;
  color: var(--accent-deep);
  text-decoration: underline;
}

.dataset-input {
  display: grid;
  gap: 4px;
  color: var(--ink);
  font-weight: 600;
}

.dataset-input input {
  min-width: 0;
  padding: 8px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--control-radius);
  color: var(--ink);
  background: var(--paper);
  font: inherit;
  font-weight: 400;
}

.dataset-error {
  margin-top: 10px;
  color: var(--bad);
}

.dataset-preview {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--rule);
}

.dataset-totals,
.dataset-samples {
  display: grid;
  gap: 6px;
  margin: 0;
}

.dataset-totals {
  grid-template-columns: repeat(3, 1fr);
}

.dataset-totals dd {
  margin: 0;
  font-weight: 700;
}

.dataset-samples {
  grid-template-columns: repeat(auto-fit, minmax(83px, 1fr));
  padding: 0;
  list-style: none;
}

.dataset-samples li {
  display: grid;
  justify-items: center;
  gap: 5px;
  padding: 6px;
  border-radius: var(--control-radius);
  background: var(--inset);
}

.dataset-samples img {
  background: #101820;
  image-rendering: pixelated;
}
</style>

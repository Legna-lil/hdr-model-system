<script setup>
import { ref } from 'vue'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
const { data, loading, error, reload } = useRemote(api.models)
const detail = ref(null)
const display = value => value === null || value === undefined ? '未记录' : value
const roles = { best: '最佳推理权重', final: '最终轮权重', checkpoint_best: '最佳训练 checkpoint', checkpoint_last: '最后训练 checkpoint' }
</script>

<template>
  <RemoteState :loading="loading" :error="error" :empty="data?.length === 0" @retry="reload">
    <section class="panel">
      <div class="panel-head"><h3>模型信息</h3><el-tag>真实元信息 · 只读</el-tag></div>
      <p class="muted">每行代表一个实验关联的模型；最佳、最终及训练 checkpoint 为同一架构的不同产物。历史 Test 指标不是本次推理的置信度。</p>
      <el-table :data="data || []">
        <el-table-column prop="id" label="模型标识" min-width="170" />
        <el-table-column prop="architecture" label="模型架构" />
        <el-table-column label="版本"><template #default="{row}">{{ display(row.version) }}</template></el-table-column>
        <el-table-column prop="experimentId" label="关联实验" min-width="130" />
        <el-table-column label="历史最佳 Test Accuracy" min-width="180"><template #default="{row}">{{ row.accuracy == null ? '未记录' : row.accuracy.toFixed(2) + '%' }}</template></el-table-column>
        <el-table-column label="实际推理状态" min-width="130"><template #default="{row}"><el-tag :type="row.active ? 'success' : 'info'">{{ row.active ? '正在用于推理' : '未用于推理' }}</el-tag></template></el-table-column>
        <el-table-column label="操作" min-width="180"><template #default="{row}"><el-button link type="primary" @click="detail = row">详情</el-button><el-button link disabled>切换（未接入）</el-button></template></el-table-column>
      </el-table>
    </section>
  </RemoteState>
  <el-dialog :model-value="!!detail" title="模型详情 · 真实实验元信息" width="80%" @close="detail = null">
    <template v-if="detail">
      <el-descriptions :column="2" border>
        <el-descriptions-item label="模型标识">{{ detail.id }}</el-descriptions-item>
        <el-descriptions-item label="架构">{{ display(detail.architecture) }}</el-descriptions-item>
        <el-descriptions-item label="版本">{{ display(detail.version) }}</el-descriptions-item>
        <el-descriptions-item label="训练时间">{{ display(detail.trainedAt) }}</el-descriptions-item>
        <el-descriptions-item label="关联实验">{{ detail.experimentId }}</el-descriptions-item>
        <el-descriptions-item label="历史最佳 Test Accuracy">{{ detail.accuracy == null ? '未记录' : detail.accuracy.toFixed(2) + '%' }} · Epoch {{ display(detail.bestEpoch) }}</el-descriptions-item>
      </el-descriptions>
      <p class="muted">指标来源：{{ detail.metricSource }}。文件修改时间不作为训练时间；训练 checkpoint 不作为额外的模型架构。</p>
      <el-table :data="detail.weights || []">
        <el-table-column label="权重角色" min-width="170"><template #default="{row}">{{ roles[row.role] || row.role }}</template></el-table-column>
        <el-table-column prop="path" label="实验内相对路径" min-width="170" />
        <el-table-column prop="type" label="文件类型" min-width="150" />
        <el-table-column label="文件状态"><template #default="{row}">{{ row.exists ? '存在' : '缺失' }}</template></el-table-column>
        <el-table-column label="大小（字节）"><template #default="{row}">{{ display(row.sizeBytes) }}</template></el-table-column>
        <el-table-column label="实际推理权重" min-width="130"><template #default="{row}">{{ row.active ? '正在使用' : '未使用' }}</template></el-table-column>
        <el-table-column label="文件修改时间（非训练时间）" min-width="240"><template #default="{row}">{{ display(row.modifiedAt) }}</template></el-table-column>
      </el-table>
    </template>
  </el-dialog>
</template>

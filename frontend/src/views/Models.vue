<script setup>
import { ref } from 'vue'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import SourceMark from '../components/SourceMark.vue'
import Stamp from '../components/Stamp.vue'
import AppIcon from '../components/AppIcon.vue'

const { data, loading, error, reload } = useRemote(api.models)
const detail = ref(null)
const display = value => (value === null || value === undefined || value === '' ? '未记录' : value)
const roles = {
  best: '最佳推理权重',
  final: '最终轮权重',
  checkpoint_best: '最佳训练 checkpoint',
  checkpoint_last: '最后训练 checkpoint',
}
</script>

<template>
  <PageHeader title="模型管理" desc="同一架构的最佳、最终与训练 checkpoint 是不同的权重文件。">
    <template #actions><SourceMark kind="real" text="真实元信息 · 只读" /></template>
  </PageHeader>

  <div class="page-body">
    <RemoteState :loading="loading" :error="error" :empty="data?.length === 0" empty-title="还没有登记模型" @retry="reload">
      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">模型列表</h2>
          <span class="panel-meta">{{ data?.length || 0 }} 个模型 · 当前推理使用「在用」权重</span>
        </div>
        <div class="table-frame">
          <table class="grid">
            <thead>
              <tr>
                <th>模型标识</th>
                <th>架构</th>
                <th>关联实验</th>
                <th>最佳 Test Accuracy</th>
                <th>推理状态</th>
                <th style="text-align: right">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="model in data" :key="model.id">
                <td class="is-key mono">{{ model.id }}</td>
                <td>{{ display(model.architecture) }}</td>
                <td class="mono">{{ display(model.experimentId) }}</td>
                <td class="mono">
                  {{ model.accuracy == null ? '未记录' : model.accuracy.toFixed(2) + '%' }}
                  <span class="muted">· E{{ display(model.bestEpoch) }}</span>
                </td>
                <td>
                  <span class="status" :data-state="model.active ? 'running' : 'cancelled'">
                    {{ model.active ? '正在用于推理' : '未用于推理' }}
                  </span>
                </td>
                <td style="text-align: right">
                  <el-button link @click="detail = model">详情</el-button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="panel-foot">
          <span>历史 Test 指标不是本次推理的置信度；模型切换功能尚未接入。</span>
          <RouterLink to="/recognition" style="color: var(--ink-3)">去试识别 →</RouterLink>
        </div>
      </section>
    </RemoteState>
  </div>

  <el-drawer :model-value="!!detail" size="720px" @close="detail = null">
    <template #header>
      <div>
        <h2 class="record-title">{{ detail?.id }}</h2>
        <p class="record-sub mono">模型记录 · {{ detail?.architecture }} · {{ display(detail?.version) }}</p>
      </div>
    </template>
    <template v-if="detail">
      <div class="row is-between" style="margin-bottom: 14px">
        <span class="muted">指标与权重来自真实实验文件，只读。</span>
        <Stamp :state="detail.active ? 'active' : 'cancelled'" :text="detail.active ? '在用' : '未用'" />
      </div>

      <dl class="fields">
        <div><dt>关联实验</dt><dd class="mono">{{ display(detail.experimentId) }}</dd></div>
        <div><dt>训练时间</dt><dd class="mono">{{ display(detail.trainedAt) }}</dd></div>
        <div><dt>最佳 Test Accuracy</dt><dd class="mono">{{ detail.accuracy == null ? '未记录' : detail.accuracy.toFixed(2) + '%' }} · E{{ display(detail.bestEpoch) }}</dd></div>
        <div><dt>权重角色</dt><dd>{{ roles[detail.weightType] || display(detail.weightType) }}</dd></div>
      </dl>

      <p class="muted" style="margin: 16px 0 10px">
        指标来源：{{ display(detail.metricSource) }}。文件修改时间不作为训练时间；训练 checkpoint 不是额外的模型架构。
      </p>

      <div class="panel is-plain">
        <div class="panel-head">
          <h2 class="panel-title">权重文件</h2>
          <span class="panel-meta">{{ detail.weights?.length || 0 }} 个</span>
        </div>
        <div class="table-frame">
          <table class="grid">
            <thead>
              <tr><th>角色</th><th>相对路径</th><th>状态</th><th>大小</th></tr>
            </thead>
            <tbody>
              <tr v-for="weight in detail.weights || []" :key="weight.path">
                <td>{{ roles[weight.role] || weight.role }}</td>
                <td class="mono">{{ weight.path }}</td>
                <td>
                  <span class="status" :data-state="weight.exists ? 'done' : 'failed'">{{ weight.exists ? '存在' : '缺失' }}</span>
                </td>
                <td class="mono" style="white-space: nowrap">{{ weight.sizeBytes == null ? '—' : (weight.sizeBytes / 1024).toFixed(0) + ' KB' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="notice" style="margin-top: 16px">
        <span class="notice-mark" style="background: var(--ink-4)" />
        <div>
          <b>切换推理模型</b>
          <p class="muted" style="margin-top: 2px">当前版本固定使用已加载的权重，模型动态切换尚未接入，因此这里不提供切换按钮。</p>
        </div>
      </div>

      <div class="row" style="margin-top: 16px">
        <RouterLink to="/recognition" class="row" style="gap: 6px">用这个模型识别 <AppIcon name="arrow" :size="14" /></RouterLink>
      </div>
    </template>
  </el-drawer>
</template>

<script setup>
import { computed } from 'vue'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import { useSystemStore } from '../stores/system'
import { auth } from '../stores/auth.js'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import Stamp from '../components/Stamp.vue'
import SourceMark from '../components/SourceMark.vue'
import AppIcon from '../components/AppIcon.vue'

const system = useSystemStore()
const { data, loading, error, reload } = useRemote(() => Promise.all([api.dashboard(), api.models()]))

const summary = computed(() => data.value?.[0] || null)
const models = computed(() => data.value?.[1] || [])
const activeModel = computed(() => models.value.find(model => model.active) || null)
const user = auth.user

const acc = value => (value === null || value === undefined ? '未记录' : value.toFixed(2) + '%')
const modelState = computed(() => (system.online === null ? 'unknown' : system.online ? 'on' : 'off'))
const pythonState = computed(() => {
  if (error.value) return 'off'
  if (loading.value || !data.value) return 'unknown'
  return 'on'
})
const accountState = computed(() => (user.value ? 'on' : 'unknown'))
</script>

<template>
  <PageHeader title="系统概览" desc="当前推理模型、服务连接状态，以及已登记的历史实验。">
    <template #actions>
      <span v-if="summary" class="mono muted">
        {{ summary.modelCount }} 个模型 · {{ summary.activeModels }} 个活跃 · {{ summary.trainingTasks }} 个实验
      </span>
    </template>
  </PageHeader>

  <div class="page-body">
    <RemoteState :loading="loading" :error="error" @retry="reload">
      <div class="split is-wide">
        <section v-if="activeModel" class="record">
          <span class="record-tab">Active model</span>
          <div class="record-head">
            <div>
              <h2 class="record-title">{{ activeModel.name || activeModel.id }}</h2>
              <p class="record-sub mono">
                来自实验 {{ activeModel.experimentId || '未登记' }} · 版本 {{ activeModel.version || '未记录' }}
              </p>
            </div>
            <div class="record-tools">
              <Stamp state="active" text="在用" />
            </div>
          </div>
          <div class="record-body">
            <dl class="fields">
              <div>
                <dt>架构</dt>
                <dd>{{ activeModel.architecture || '未记录' }}</dd>
              </div>
              <div>
                <dt>最佳 Test Accuracy</dt>
                <dd class="emphasis">{{ acc(activeModel.accuracy) }}</dd>
              </div>
              <div>
                <dt>最佳 Epoch</dt>
                <dd class="mono">{{ activeModel.bestEpoch ?? '未记录' }}</dd>
              </div>
              <div>
                <dt>权重文件</dt>
                <dd class="mono">{{ activeModel.weights?.length ?? 0 }} 个</dd>
              </div>
            </dl>
            <p class="muted" style="margin-top: 14px">
              指标来源：{{ activeModel.metricSource || '真实实验文件' }}。历史 Test 指标不是本次推理的置信度。
            </p>
          </div>
          <div class="record-foot">
            <span>每次识别都调用这个权重，切换功能尚未接入。</span>
            <RouterLink class="row" to="/models" style="gap: 6px">查看模型详情 <AppIcon name="arrow" :size="14" /></RouterLink>
          </div>
        </section>

        <section v-else class="record">
          <span class="record-tab">Active model</span>
          <div class="record-head">
            <div>
              <h2 class="record-title">暂无活跃模型</h2>
              <p class="record-sub">模型文件未登记或全部标记为未使用。</p>
            </div>
            <Stamp state="cancelled" text="无在用" />
          </div>
          <div class="record-body">
            <p class="muted">完成一次在线训练后，模型会自动登记到模型管理页。</p>
          </div>
        </section>

        <section class="panel">
          <div class="panel-head">
            <h2 class="panel-title">服务链路</h2>
            <span class="panel-meta"><SourceMark kind="real" text="本地进程" /></span>
          </div>
          <div class="panel-body stack is-tight">
            <div class="row is-between">
              <span class="status" :data-state="system.online ? 'done' : system.online === false ? 'failed' : 'queued'">
                Spring Boot API
              </span>
              <span class="mono muted">{{ system.online === null ? '检查中' : system.online ? '已连接' : '未连接' }}</span>
            </div>
            <div class="row is-between">
              <span class="status" :data-state="pythonState === 'on' ? 'done' : pythonState === 'off' ? 'failed' : 'queued'">
                模型服务 · Python
              </span>
              <span class="mono muted">{{ pythonState === 'unknown' ? '检查中' : pythonState === 'on' ? '可读取' : '不可用' }}</span>
            </div>
            <div class="row is-between">
              <span class="status" :data-state="accountState === 'on' ? 'done' : 'queued'">用户库 · SQLite</span>
              <span class="mono muted">{{ user ? (user.role === 'ADMIN' ? '管理员会话' : '普通用户会话') : '未登录' }}</span>
            </div>
            <p class="muted" style="margin-top: 6px">
              后端地址 localhost:8080，模型服务 localhost:8000。失败时页面会给出原因和重试入口。
            </p>
          </div>
        </section>
      </div>

      <section class="panel">
        <div class="panel-head">
          <h2 class="panel-title">实验索引</h2>
          <span class="panel-meta">
            <SourceMark kind="real" text="真实实验文件" />
            <RouterLink to="/monitor" class="row" style="gap: 6px; color: var(--ink-2)">训练监控 <AppIcon name="arrow" :size="14" /></RouterLink>
          </span>
        </div>
        <div v-if="summary?.recentTasks?.length" class="table-frame">
          <table class="grid">
            <thead>
              <tr>
                <th>实验</th>
                <th class="hide-sm">记录类型</th>
                <th>已记录 Epoch</th>
                <th>最佳 Test Accuracy</th>
                <th class="hide-sm">最佳 Epoch</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="task in summary.recentTasks" :key="task.id">
                <td class="is-key">{{ task.name }}</td>
                <td class="hide-sm">{{ task.status }}</td>
                <td class="mono">{{ task.epochCount }}</td>
                <td class="mono">{{ acc(task.bestAccuracy) }}</td>
                <td class="hide-sm mono">{{ task.bestEpoch ?? '未记录' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-else class="empty">
          <b>还没有登记的实验</b>
          <p>完成一次训练后，实验会以只读记录出现在这里。</p>
          <RouterLink to="/training">去配置一次训练 →</RouterLink>
        </div>
        <div class="panel-foot">
          <span>最佳准确率来自 MNIST 测试集，不等于网页手写识别准确率。</span>
          <RouterLink to="/statistics" style="color: var(--ink-3)">识别统计仍为演示数据 →</RouterLink>
        </div>
      </section>
    </RemoteState>
  </div>
</template>

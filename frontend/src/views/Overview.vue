<script setup>
import { computed } from 'vue'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import { useSystemStore } from '../stores/system'
import { auth } from '../stores/auth.js'
import RemoteState from '../components/RemoteState.vue'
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
const metrics = computed(() => summary.value ? [
  { label: '已登记模型', value: summary.value.modelCount, icon: 'models', to: '/models' },
  { label: '在用模型', value: summary.value.activeModels, icon: 'recognition', to: '/recognition' },
  { label: '历史实验', value: summary.value.trainingTasks, icon: 'monitor', to: '/monitor' },
] : [])
const percent = value => (value == null ? '暂无' : (value * 100).toFixed(1) + '%')
const quality = computed(() => summary.value ? [
  { label: '识别总量（近 7 天）', value: summary.value.recognitionTotal ?? 0, note: `成功 ${summary.value.successCount ?? 0} · 失败 ${summary.value.failureCount ?? 0}` },
  { label: '人工成功率', value: percent(summary.value.verifiedRate), note: `正确 ${summary.value.verifiedCorrect ?? 0} · 错误 ${summary.value.verifiedIncorrect ?? 0}` },
  { label: '低质样本', value: summary.value.lowConfidenceCount ?? 0, note: '成功识别且置信度低于 0.4' },
] : [])
const pythonState = computed(() => {
  if (error.value) return 'off'
  if (loading.value || !data.value) return 'unknown'
  return 'on'
})
const accountState = computed(() => (user.value ? 'on' : 'unknown'))
</script>

<template>
  <div class="page-body">
    <section class="overview-hero">
      <div class="overview-hero-copy">
        <h1>手写数字识别</h1>
        <p>在画布上手写或上传图片，使用当前模型识别单数字和数字串。</p>
        <div class="overview-actions">
          <RouterLink class="overview-cta is-primary" to="/recognition">开始识别 <AppIcon name="arrow" :size="17" /></RouterLink>
          <RouterLink class="overview-cta" to="/training">训练模型</RouterLink>
        </div>
      </div>
      <div class="overview-art" aria-hidden="true">
        <div class="overview-digit">6</div>
        <span class="overview-scan"></span>
      </div>
    </section>
    <RemoteState :loading="loading" :error="error" @retry="reload">
      <div v-if="metrics.length" class="overview-metrics" aria-label="系统概览">
        <RouterLink v-for="metric in metrics" :key="metric.label" :to="metric.to" class="panel overview-metric">
          <div class="overview-metric-head"><span><AppIcon :name="metric.icon" />{{ metric.label }}</span><AppIcon name="arrow" :size="16" /></div>
          <strong class="num">{{ metric.value }}</strong>
        </RouterLink>
      </div>
      <section v-if="quality.length" class="panel quality-panel" aria-label="识别质量">
        <div v-for="item in quality" :key="item.label" class="quality-item">
          <span class="label">{{ item.label }}</span>
          <b class="mono">{{ item.value }}</b>
          <span class="muted">{{ item.note }}</span>
        </div>
      </section>
      <div class="split is-wide">
        <section v-if="activeModel" class="record">
          <div class="record-head">
            <div>
              <p class="record-sub overview-model-label">当前识别模型</p>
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
            <RouterLink to="/recognition">切换识别模型</RouterLink>
            <span>每次识别都调用这个权重，切换功能已接入。</span>
            <RouterLink class="row" to="/models" style="gap: 6px">查看模型详情 <AppIcon name="arrow" :size="14" /></RouterLink>
          </div>
        </section>

        <section v-else class="record">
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
          <span>最佳准确率来自对应实验的测试集。</span>
          <RouterLink to="/statistics" style="color: var(--ink-3)">查看真实识别统计 →</RouterLink>
        </div>
      </section>
    </RemoteState>
  </div>
</template>

<style scoped>
.page-body { margin-top: 0; }

.overview-hero {
  position: relative;
  isolation: isolate;
  display: grid;
  grid-template-columns: minmax(0, 1fr) clamp(160px, 29vw, 370px);
  align-items: center;
  min-height: 238px;
  overflow: hidden;
  padding: clamp(24px, 3vw, 46px);
  border-radius: 21px;
  background: radial-gradient(ellipse at 95% 0%, #4f7beb 0%, transparent 65%), linear-gradient(118deg, #142754, #2146a2);
  box-shadow: 0 12px 28px #193e8530;
  color: #fff;
}

.overview-hero-copy { z-index: 1; }
.overview-hero h1 { font-size: clamp(28px, 3.6vw, 52px); line-height: 1.2; letter-spacing: -0.045em; }
.overview-hero p { margin-top: 14px; max-width: 38ch; color: #e0e9ff; line-height: 1.7; }
.overview-actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 26px; }

.overview-cta {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  min-height: 42px;
  padding: 0 15px;
  border: 1px solid #ffffff60;
  border-radius: var(--control-radius);
  color: #fff;
  font-weight: 650;
  text-decoration: none;
}

.overview-cta:hover { color: #fff; background: #ffffff20; }
.overview-cta.is-primary { border-color: #fff; background: #fff; color: #23449b; }
.overview-cta.is-primary:hover { background: #eaf0ff; }
.overview-cta:focus-visible { outline-color: #fff; }

.overview-art {
  position: relative;
  display: grid;
  place-items: center;
  min-height: 178px;
  background-image: radial-gradient(circle, #dbe6ff66 1px, transparent 1.5px);
  background-size: 19px 19px;
  mask-image: linear-gradient(90deg, transparent, #000 24%, #000 84%, transparent);
}

.overview-digit {
  display: grid;
  place-items: center;
  width: 132px;
  height: 132px;
  border: 1px solid #cedcff7a;
  border-radius: 26px;
  background: linear-gradient(150deg, #b3c9ff38, #b3c9ff0c);
  box-shadow: 0 15px 25px #102b8045, inset 0 0 20px #ffffff14;
  color: #f0f5ff;
  font: italic 700 106px/1 'Segoe UI', sans-serif;
  transform: rotate(-9deg);
}

.overview-scan {
  position: absolute;
  inset: 50% 12% auto;
  height: 1px;
  background: linear-gradient(90deg, transparent, #a7d3ff, transparent);
  box-shadow: 0 0 12px #bed8ff;
}

.overview-metrics { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 18px; }
.overview-metric { display: grid; gap: 8px; padding: 16px 19px; text-decoration: none; }
.overview-metric:hover { border-color: #9db5ed; }
.overview-metric-head, .overview-metric-head span { display: flex; align-items: center; gap: 8px; }
.overview-metric-head { justify-content: space-between; color: var(--ink-3); }
.overview-metric-head svg { color: var(--accent); }
.overview-metric strong { font-size: 30px; color: var(--ink); }
.overview-model-label { margin: 0 0 5px; }
.quality-panel { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 0; padding: 0; }
.quality-item { display: grid; gap: 5px; padding: 14px 18px; }
.quality-item + .quality-item { border-left: 1px solid var(--rule); }
.quality-item .label { color: var(--ink-3); font-size: 11.5px; }
.quality-item b { font-size: 22px; color: var(--ink); }
.quality-item .muted { font-size: 11.5px; }

@media (max-width: 610px) {
  .overview-hero { grid-template-columns: minmax(0, 1fr); }
  .overview-art { display: none; }
  .overview-metrics { gap: 8px; }
  .overview-metric { padding: 12px 9px; }
  .overview-metric-head { font-size: 12px; }
  .overview-metric-head > svg { display: none; }
  .quality-panel { grid-template-columns: minmax(0, 1fr); }
  .quality-item + .quality-item { border-left: 0; border-top: 1px solid var(--rule); }
}
</style>

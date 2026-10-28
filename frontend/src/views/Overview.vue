<script setup>
import { computed } from 'vue'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import DataChart from '../components/DataChart.vue'
const { data, loading, error, reload } = useRemote(api.dashboard)
const demo = useRemote(api.statistics)
const demoRecognitions = computed(() => demo.data.value?.recognitionTrend.reduce((sum, count) => sum + count, 0))
</script>

<template>
  <RemoteState :loading="loading" :error="error" @retry="reload">
    <template v-if="data">
      <el-tag class="source-tag" type="success">模型与实验指标：真实本地实验文件</el-tag>
      <div class="cards">
        <div class="metric" v-for="(item, i) in [['模型总数', data.modelCount], ['活跃推理模型', data.activeModels], ['历史实验数', data.trainingTasks], ['历史最佳 Test Accuracy', data.bestAccuracy == null ? '未记录' : data.bestAccuracy.toFixed(2) + '%']]" :key="i">
          <span>{{ item[0] }}</span><strong>{{ item[1] }}</strong><small>{{ i === 3 ? '最佳 Epoch：' + (data.bestEpoch ?? '未记录') : '真实数据 · 不包含演示模型' }}</small>
        </div>
      </div>
      <section class="panel">
        <div class="panel-head"><h3>历史实验记录</h3><RouterLink to="/monitor">查看训练历史 →</RouterLink></div>
        <el-table v-if="data.recentTasks?.length" :data="data.recentTasks">
          <el-table-column prop="name" label="实验名称" /><el-table-column prop="status" label="记录类型" />
          <el-table-column prop="epochCount" label="已记录 Epoch" />
          <el-table-column label="历史最佳 Test Accuracy"><template #default="{row}">{{ row.bestAccuracy == null ? '未记录' : row.bestAccuracy.toFixed(2) + '%' }}</template></el-table-column>
        </el-table>
        <el-empty v-else description="暂无历史实验" />
      </section>
    </template>
  </RemoteState>
  <section class="panel">
    <div class="panel-head"><h3>识别统计 · 演示区域</h3><el-tag type="warning">尚未持久化，不代表真实使用量</el-tag></div>
    <p class="muted">以下次数与趋势全部来自独立演示接口，不参与上方真实模型与实验指标计算。</p>
    <RemoteState :loading="demo.loading.value" :error="demo.error.value" @retry="demo.reload">
      <template v-if="demo.data.value"><p>近七日识别次数（演示）：<strong>{{ demoRecognitions }}</strong></p><DataChart title="近七日识别趋势（演示）" :labels="demo.data.value.dates" :series="[{name:'识别次数（演示）',data:demo.data.value.recognitionTrend}]" /></template>
    </RemoteState>
  </section>
</template>

<style scoped>
.source-tag { margin-bottom: 16px; }
</style>

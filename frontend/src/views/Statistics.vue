<script setup>
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import PageHeader from '../components/PageHeader.vue'
import SourceMark from '../components/SourceMark.vue'
import DataChart from '../components/DataChart.vue'

const { data, loading, error, reload } = useRemote(api.statistics)
const digits = Array.from({ length: 10 }, (_, index) => String(index))
const total = data => (data?.recognitionTrend || []).reduce((sum, value) => sum + value, 0)
</script>

<template>
  <PageHeader title="统计分析" desc="识别记录尚未持久化；以下图表来自独立演示接口。">
    <template #actions>
      <span v-if="data" class="mono muted">演示区间合计 {{ total(data) }} 次</span>
      <SourceMark kind="demo" text="演示数据" />
    </template>
  </PageHeader>

  <div class="page-body">
    <div class="notice">
      <span class="notice-mark" style="background: var(--warn)" />
      <div>
        <b>这不是真实使用量</b>
        <p class="muted" style="margin-top: 2px">
          演示接口与真实模型、实验指标相互独立，不参与概览页的计算；识别记录落库后，这里才会换成真实数据。
        </p>
      </div>
    </div>

    <RemoteState :loading="loading" :error="error" @retry="reload">
      <template v-if="data">
        <DataChart
          title="识别次数趋势"
          :labels="data.dates"
          :series="[{ name: '识别次数', data: data.recognitionTrend }]"
          :height="200"
          source-label="演示数据"
          source-kind="demo"
        />
        <div class="split">
          <DataChart
            title="数字类别分布"
            type="bar"
            :labels="digits"
            :series="[{ name: '次数', data: data.digitDistribution }]"
            :height="200"
            source-label="演示数据"
            source-kind="demo"
          />
          <DataChart
            title="模型使用统计"
            type="bar"
            :labels="data.modelNames"
            :series="[{ name: '使用次数', data: data.modelUsage }]"
            :height="200"
            source-label="演示数据"
            source-kind="demo"
          />
        </div>
      </template>
    </RemoteState>
  </div>
</template>

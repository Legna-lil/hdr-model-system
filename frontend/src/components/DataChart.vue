<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import SourceMark from './SourceMark.vue'

const props = defineProps({
  title: { type: String, required: true },
  labels: { type: Array, default: () => [] },
  series: { type: Array, default: () => [] },
  type: { type: String, default: 'line' },
  sourceLabel: { type: String, default: '真实数据' },
  sourceKind: { type: String, default: 'real' },
  percentage: Boolean,
  height: { type: Number, default: 210 },
})

const host = ref(null)
const mono = "'Cascadia Mono', Consolas, monospace"
let chart
let observer

function render() {
  if (!chart) return
  chart.setOption(
    {
      animationDuration: 420,
      animationEasing: 'cubicOut',
      grid: { left: 4, right: 18, top: 28, bottom: 4, containLabel: true },
      color: ['#2563eb', '#12203a', '#7fa3f5'],
      tooltip: {
        trigger: 'axis',
        backgroundColor: '#ffffff',
        borderColor: '#d9e2f0',
        borderWidth: 1,
        padding: [8, 10],
        textStyle: { color: '#3a4b66', fontSize: 11, fontFamily: mono },
        axisPointer: { lineStyle: { color: '#c3d0e4', type: 'dashed' } },
      },
      legend: {
        top: 0,
        right: 0,
        icon: 'rect',
        itemWidth: 8,
        itemHeight: 8,
        itemGap: 14,
        textStyle: { color: '#3a4b66', fontSize: 10.5, fontFamily: mono },
      },
      xAxis: {
        type: 'category',
        boundaryGap: props.type === 'bar',
        data: props.labels,
        axisLine: { lineStyle: { color: '#d9e2f0' } },
        axisTick: { show: false },
        axisLabel: { color: '#5c6c85', fontSize: 10, fontFamily: mono, hideOverlap: true },
      },
      yAxis: {
        type: 'value',
        min: props.percentage ? 0 : undefined,
        max: props.percentage ? 100 : undefined,
        splitLine: { lineStyle: { color: '#e8eef8' } },
        axisLine: { show: false },
        axisTick: { show: false },
        axisLabel: { color: '#5c6c85', fontSize: 10, fontFamily: mono },
      },
      series: props.series.map(item => ({
        name: item.name,
        data: item.data,
        type: props.type,
        smooth: false,
        showSymbol: false,
        symbolSize: 4,
        lineStyle: { width: 1.5 },
        itemStyle: { borderRadius: props.type === 'bar' ? [1, 1, 0, 0] : 0 },
        barMaxWidth: 22,
        emphasis: { focus: 'series' },
      })),
    },
    true,
  )
}

onMounted(() => {
  chart = echarts.init(host.value)
  render()
  observer = new ResizeObserver(() => chart?.resize())
  observer.observe(host.value)
})

watch(() => [props.labels, props.series, props.type, props.percentage], render, { deep: true })

onBeforeUnmount(() => {
  observer?.disconnect()
  chart?.dispose()
})
</script>

<template>
  <section class="panel">
    <div class="panel-head">
      <h2 class="panel-title">{{ title }}</h2>
      <span class="panel-meta"><SourceMark :kind="sourceKind" :text="sourceLabel" /></span>
    </div>
    <div
      ref="host"
      :style="{ height: height + 'px' }"
      role="img"
      :aria-label="title + '（' + sourceLabel + '）'"
    />
  </section>
</template>

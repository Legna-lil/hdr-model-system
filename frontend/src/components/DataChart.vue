<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import SourceMark from './SourceMark.vue'

const props = defineProps({
  title: { type: String, required: true },
  description: { type: String, default: '' },
  labels: { type: Array, default: () => [] },
  series: { type: Array, default: () => [] },
  type: { type: String, default: 'line' },
  sourceLabel: { type: String, default: '真实数据' },
  sourceKind: { type: String, default: 'real' },
  percentage: Boolean,
  horizontal: Boolean,
  showAllLabels: Boolean,
  integerTicks: Boolean,
  height: { type: Number, default: 210 },
})

const host = ref(null)
const mono = "'Cascadia Mono', Consolas, 'Microsoft YaHei UI', monospace"
const primary = '#315fd9'
const teal = '#087b72'
const axisInk = '#50627b'
let chart
let observer

function render() {
  if (!chart) return
  const isBar = props.type === 'bar'
  const hasLegend = props.series.length > 1
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const categoryAxis = {
    type: 'category', boundaryGap: isBar, data: props.labels,
    axisLine: { lineStyle: { color: '#dce5f2' } }, axisTick: { show: false },
    axisLabel: {
      color: axisInk, fontSize: 11, fontFamily: mono, lineHeight: 15, margin: 10,
      hideOverlap: !(props.showAllLabels || props.horizontal),
      interval: props.showAllLabels || props.horizontal ? 0 : 'auto',
      showMinLabel: props.showAllLabels ? true : undefined,
      showMaxLabel: props.showAllLabels ? true : undefined,
      formatter: value => {
        const text = String(value)
        if (props.horizontal) return text.match(/.{1,22}/g)?.join('\n') || text
        if (props.showAllLabels && /^\d{4}-\d{2}-\d{2}$/.test(text)) return text.slice(0, 4) + '\n' + text.slice(5)
        return text
      },
    },
  }
  const valueAxis = {
    type: 'value', min: props.percentage ? 0 : undefined, max: props.percentage ? 100 : undefined,
    minInterval: props.horizontal || props.integerTicks ? 1 : undefined,
    splitLine: { lineStyle: { color: '#e7edf7', type: 'dashed' } },
    axisLine: { show: false }, axisTick: { show: false },
    axisLabel: {
      color: axisInk, fontSize: 11, fontFamily: mono, margin: 10,
      formatter: props.percentage ? '{value}%' : undefined,
    },
  }
  chart.setOption(
    {
      animation: !reduceMotion,
      animationDuration: 380,
      animationEasing: 'cubicOut',
      grid: {
        left: props.showAllLabels ? 30 : 18, right: props.showAllLabels ? 30 : 22,
        top: hasLegend ? 36 : 17, bottom: 18, containLabel: true,
      },
      color: props.horizontal ? [teal, primary, '#a66a35'] : [primary, teal, '#a66a35'],
      tooltip: {
        trigger: 'axis',
        backgroundColor: '#ffffff',
        borderColor: '#dce5f2',
        borderWidth: 1,
        padding: [10, 12],
        confine: true,
        textStyle: { color: '#263954', fontSize: 12, fontFamily: mono },
        axisPointer: { lineStyle: { color: '#a8b8d4', type: 'dashed' } },
      },
      legend: {
        show: hasLegend,
        top: 7,
        right: 18,
        icon: 'roundRect',
        itemWidth: 8,
        itemHeight: 8,
        itemGap: 14,
        textStyle: { color: '#263954', fontSize: 11, fontFamily: mono },
      },
      xAxis: props.horizontal ? valueAxis : categoryAxis,
      yAxis: props.horizontal ? { ...categoryAxis, inverse: true } : valueAxis,
      series: props.series.map(item => ({
        name: item.name,
        data: item.data,
        type: props.type,
        smooth: false,
        showSymbol: props.showAllLabels,
        symbolSize: 6,
        lineStyle: { width: 2.5 },
        areaStyle: !isBar && props.showAllLabels && !hasLegend ? {
          color: {
            type: 'linear', x: 0, y: 0, x2: 0, y2: 1,
            colorStops: [{ offset: 0, color: '#315fd939' }, { offset: 1, color: '#315fd902' }],
          },
        } : undefined,
        itemStyle: { borderRadius: isBar ? (props.horizontal ? [0, 5, 5, 0] : [5, 5, 0, 0]) : 0 },
        barMaxWidth: 28,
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

watch(() => [props.labels, props.series, props.type, props.percentage, props.horizontal, props.showAllLabels, props.integerTicks], render, { deep: true })

onBeforeUnmount(() => {
  observer?.disconnect()
  chart?.dispose()
})
</script>

<template>
  <section class="panel">
    <div class="panel-head">
      <div>
        <h2 class="panel-title">{{ title }}</h2>
        <p v-if="description" class="muted">{{ description }}</p>
      </div>
      <span v-if="sourceLabel" class="panel-meta"><SourceMark :kind="sourceKind" :text="sourceLabel" /></span>
    </div>
    <div
      ref="host"
      :style="{ height: height + 'px' }"
      role="img"
      :aria-label="[title, description, sourceLabel].filter(Boolean).join('，')"
    />
  </section>
</template>

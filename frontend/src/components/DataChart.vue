<script setup>
import { ref, watch, onMounted, onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'
const props=defineProps({title:String,labels:Array,series:Array,type:{type:String,default:'line'}})
const host=ref(null);let chart,observer
function render(){if(!chart)return;chart.setOption({tooltip:{trigger:'axis'},legend:{bottom:0},grid:{left:48,right:24,top:24,bottom:56},xAxis:{type:'category',data:props.labels},yAxis:{type:'value'},color:['#4676ed','#21b39a'],series:props.series.map(s=>({...s,type:props.type,smooth:true,barMaxWidth:38}))},true)}
onMounted(()=>{chart=echarts.init(host.value);render();observer=new ResizeObserver(()=>chart.resize());observer.observe(host.value)})
watch(()=>[props.labels,props.series,props.type],render,{deep:true})
onBeforeUnmount(()=>{observer?.disconnect();chart?.dispose()})
</script>
<template><section class="panel"><div class="panel-head"><h3>{{title}}</h3><span class="muted">演示数据</span></div><div ref="host" class="chart" role="img" :aria-label="title+'（演示数据）'"></div></section></template>

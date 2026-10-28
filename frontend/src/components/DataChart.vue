<script setup>
import { ref, watch, onMounted, onBeforeUnmount } from 'vue'
import * as echarts from 'echarts'
const props=defineProps({title:String,labels:Array,series:Array,type:{type:String,default:'line'},sourceLabel:{type:String,default:'演示数据'},percentage:Boolean})
const host=ref(null);let chart,observer
function render(){if(!chart)return;chart.setOption({tooltip:{trigger:'axis'},legend:{bottom:0},grid:{left:48,right:24,top:24,bottom:56},xAxis:{type:'category',data:props.labels},yAxis:{type:'value',min:props.percentage?0:undefined,max:props.percentage?100:undefined},color:['#4676ed','#21b39a'],series:props.series.map(s=>({...s,type:props.type,smooth:true,barMaxWidth:38}))},true)}
onMounted(()=>{chart=echarts.init(host.value);render();observer=new ResizeObserver(()=>chart.resize());observer.observe(host.value)})
watch(()=>[props.labels,props.series,props.type,props.percentage],render,{deep:true})
onBeforeUnmount(()=>{observer?.disconnect();chart?.dispose()})
</script>
<template><section class="panel"><div class="panel-head"><h3>{{title}}</h3><span class="muted">{{sourceLabel}}</span></div><div ref="host" class="chart" role="img" :aria-label="title+'（'+sourceLabel+'）'"></div></section></template>

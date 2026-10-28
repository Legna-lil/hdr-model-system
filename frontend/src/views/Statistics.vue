<script setup>
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import DataChart from '../components/DataChart.vue'
const {data,loading,error,reload}=useRemote(api.statistics)
</script>
<template><RemoteState :loading="loading" :error="error" @retry="reload"><template v-if="data"><DataChart title="识别次数趋势" :labels="data.dates" :series="[{name:'识别次数',data:data.recognitionTrend}]"/><div class="two-columns"><DataChart title="数字类别分布" type="bar" :labels="Array.from({length:10},(_,i)=>String(i))" :series="[{name:'次数',data:data.digitDistribution}]"/><DataChart title="模型使用统计" type="bar" :labels="data.modelNames" :series="[{name:'使用次数',data:data.modelUsage}]"/></div></template></RemoteState></template>

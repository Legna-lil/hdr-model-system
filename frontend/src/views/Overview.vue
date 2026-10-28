<script setup>
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import DataChart from '../components/DataChart.vue'
const {data,loading,error,reload}=useRemote(api.dashboard)
</script>
<template><RemoteState :loading="loading" :error="error" @retry="reload"><template v-if="data"><div class="cards"><div class="metric" v-for="(item,i) in [['模型总数',data.modelCount],['活跃模型',data.activeModels],['训练任务',data.trainingTasks],['识别次数',data.recognitions]]" :key="i"><span>{{item[0]}}</span><strong>{{item[1].toLocaleString()}}</strong><small>演示数据 · 历史汇总</small></div></div><DataChart title="近七日识别趋势" :labels="data.statistics.dates" :series="[{name:'识别次数',data:data.statistics.recognitionTrend}]"/><section class="panel"><div class="panel-head"><h3>近期训练任务</h3><RouterLink to="/monitor">查看全部 →</RouterLink></div><el-table :data="data.recentTasks"><el-table-column prop="name" label="任务名称"/><el-table-column prop="status" label="演示状态"/><el-table-column label="进度"><template #default="{row}"><el-progress :percentage="row.progress"/></template></el-table-column></el-table></section></template></RemoteState></template>

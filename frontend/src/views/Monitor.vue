<script setup>
import { ref } from 'vue'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
import DataChart from '../components/DataChart.vue'
const {data,loading,error,reload}=useRemote(api.tasks),selected=ref(null),detailError=ref(''),detailLoading=ref(false)
let request=0
async function select(row){const current=++request;selected.value=null;detailError.value='';detailLoading.value=true;try{const task=await api.task(row.id);if(current===request)selected.value=task}catch(e){if(current===request)detailError.value=e.message}finally{if(current===request)detailLoading.value=false}}
</script>
<template><RemoteState :loading="loading" :error="error" :empty="data?.length===0" @retry="reload"><section class="panel"><h3>训练任务 · 静态演示</h3><el-table :data="data || []"><el-table-column prop="name" label="任务名称"/><el-table-column prop="status" label="状态"/><el-table-column label="进度"><template #default="{row}"><el-progress :percentage="row.progress"/></template></el-table-column><el-table-column label="操作" width="100"><template #default="{row}"><el-button link type="primary" @click="select(row)">查看监控</el-button></template></el-table-column></el-table></section></RemoteState><div v-loading="detailLoading"><el-alert v-if="detailError" :title="detailError" type="error"/><template v-if="selected"><section class="panel"><h3>{{selected.name}}</h3><el-descriptions :column="3" border><el-descriptions-item v-for="(value,key) in selected.parameters" :key="key" :label="key">{{value}}</el-descriptions-item></el-descriptions></section><div class="two-columns"><DataChart title="Loss" :labels="selected.epochs.map(String)" :series="[{name:'Loss',data:selected.loss}]"/><DataChart title="Accuracy (%)" :labels="selected.epochs.map(String)" :series="[{name:'Accuracy',data:selected.accuracy}]"/></div><section class="panel"><h3>训练日志（演示）</h3><pre>{{selected.logs.join('\n')}}</pre></section></template><el-empty v-else-if="!detailLoading && !detailError" description="选择任务查看演示曲线、参数与日志"/></div></template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api'
import { useRemote } from '../composables/useRemote'
import RemoteState from '../components/RemoteState.vue'
const {data,loading,error,reload}=useRemote(api.models),detail=ref(null)
</script>
<template><RemoteState :loading="loading" :error="error" :empty="data?.length===0" @retry="reload"><section class="panel"><h3>模型仓库 <small class="muted">演示数据</small></h3><el-table :data="data || []"><el-table-column prop="name" label="模型名称" min-width="180"/><el-table-column prop="version" label="版本"/><el-table-column prop="trainedAt" label="训练时间" min-width="170"/><el-table-column label="准确率"><template #default="{row}">{{row.accuracy}}%</template></el-table-column><el-table-column label="演示状态"><template #default="{row}"><el-tag :type="row.active?'success':'info'">{{row.active?'活跃':'未激活'}}</el-tag></template></el-table-column><el-table-column label="操作" min-width="180"><template #default="{row}"><el-button link type="primary" @click="detail=row">详情</el-button><el-button link @click="ElMessage.info('模型加载与切换尚未接入，未更改活跃模型。')">切换（未接入）</el-button></template></el-table-column></el-table></section></RemoteState><el-dialog :model-value="!!detail" title="模型详情 · 演示数据" @close="detail=null"><el-descriptions v-if="detail" :column="1" border><el-descriptions-item v-for="(value,key) in detail" :key="key" :label="key">{{value}}</el-descriptions-item></el-descriptions></el-dialog></template>

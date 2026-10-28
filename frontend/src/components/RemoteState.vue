<script setup>
defineProps({loading:Boolean,error:String,empty:Boolean})
defineEmits(['retry'])
</script>
<template><div v-loading="loading" :aria-busy="loading" class="remote"><el-alert v-if="error" :title="error" type="error" :closable="false" show-icon/><el-button v-if="error" class="retry" @click="$emit('retry')">重新加载</el-button><el-empty v-else-if="empty && !loading" description="暂无数据"/><slot v-else-if="!error" /></div></template>

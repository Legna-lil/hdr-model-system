<script setup>
defineProps({
  loading: Boolean,
  error: { type: String, default: '' },
  empty: Boolean,
  emptyTitle: { type: String, default: '暂无数据' },
  emptyText: { type: String, default: '' },
})
defineEmits(['retry'])
</script>

<template>
  <div class="remote">
    <div v-if="loading" class="loading-line" role="progressbar" aria-label="加载中" />
    <div v-if="error" class="notice" role="alert">
      <span class="notice-mark" />
      <div>
        <b>加载失败</b>
        <p class="muted" style="margin-top: 2px">{{ error }}</p>
      </div>
      <span class="notice-actions"><el-button size="small" @click="$emit('retry')">重试</el-button></span>
    </div>
    <div v-else-if="empty && !loading" class="empty">
      <b>{{ emptyTitle }}</b>
      <p v-if="emptyText">{{ emptyText }}</p>
      <slot name="empty" />
    </div>
    <slot v-else-if="!loading" />
  </div>
</template>

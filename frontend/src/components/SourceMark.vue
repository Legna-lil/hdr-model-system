<script setup>
defineProps({
  kind: { type: String, default: 'real' },
  text: { type: String, default: '真实数据' },
})
</script>

<template>
  <span class="source-mark" :class="kind === 'demo' ? 'is-demo' : 'is-real'">{{ text }}</span>
</template>

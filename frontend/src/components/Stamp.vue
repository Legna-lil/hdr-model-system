<script setup>
defineProps({
  state: { type: String, default: 'idle' },
  text: { type: String, required: true },
})
</script>

<template>
  <span class="stamp" :data-state="state">{{ text }}</span>
</template>

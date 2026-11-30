<script setup>
const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 18 },
})

// One drawn family: 20×20 box, 1.5 stroke, square caps and joins.
const paths = {
  overview: '<rect x="3" y="3" width="14" height="14" rx="1"/><path d="M3 7.5h14M8.5 7.5V17"/>',
  training: '<path d="M3.5 6h13M3.5 10h13M3.5 14h13"/><circle cx="8" cy="6" r="1.7"/><circle cx="13" cy="10" r="1.7"/><circle cx="6.5" cy="14" r="1.7"/>',
  monitor: '<path d="M3 17V3"/><path d="M3 17h14"/><path d="M6 13l3.5-4.5L13 12l4-5.5"/>',
  models: '<path d="M10 2.8l7 3.7-7 3.7-7-3.7 7-3.7z"/><path d="M3 10.7l7 3.7 7-3.7"/><path d="M3 14.4l7 3.7 7-3.7"/>',
  recognition: '<path d="M3.5 16.5l1.2-4.3 8.6-8.6 3.1 3.1-8.6 8.6-4.3 1.2z"/><path d="M11.1 4.6l3.1 3.1"/>',
  users: '<circle cx="10" cy="6.8" r="3.1"/><path d="M3.8 17.2c0-3.2 2.8-5.4 6.2-5.4s6.2 2.2 6.2 5.4"/>',
  stats: '<path d="M3 17V3"/><path d="M3 17h14"/><path d="M7 16.5v-4.5M11 16.5V7.5M15 16.5v-2.5"/>',
  logout: '<path d="M9.5 3.5H4v13h5.5"/><path d="M12 7l3.2 3-3.2 3"/><path d="M15.2 10H7.5"/>',
  refresh: '<path d="M16.5 10a6.5 6.5 0 1 1-1.9-4.6"/><path d="M16.5 3v4.2h-4.2"/>',
  search: '<circle cx="8.8" cy="8.8" r="5.1"/><path d="M12.6 12.6L17 17"/>',
  chevron: '<path d="M6 8.2l4 4 4-4"/>',
  close: '<path d="M5 5l10 10M15 5L5 15"/>',
  arrow: '<path d="M3.5 10h12.5M12 6l4 4-4 4"/>',
  stop: '<rect x="6" y="6" width="8" height="8" rx="0.5"/>',
  alert: '<path d="M10 3l7.2 13.4H2.8L10 3z"/><path d="M10 8v4M10 14.2v.6"/>',
  check: '<path d="M4 10.6l4 4L16 6"/>',
  info: '<circle cx="10" cy="10" r="7"/><path d="M10 9v5.2M10 6.2v.6"/>',
  grid: '<rect x="3" y="3" width="6" height="6" rx="1.2"/><rect x="11" y="3" width="6" height="6" rx="1.2"/><rect x="3" y="11" width="6" height="6" rx="1.2"/><rect x="11" y="11" width="6" height="6" rx="1.2"/>',
  dataset: '<path d="M3 5.2h4.6l1.7 2H17v8.3H3z"/><path d="M6.6 12.4l2.1 2.6 1.6-1.8 2.7 3.3"/>',
  eraser: '<path d="M5.8 17.5 2.2 13.9c-.8-.8-.8-2.1 0-2.8l8-8c.8-.8 2.1-.8 2.8 0l4.7 4.7c.8.8.8 2.1 0 2.8L10.8 17.5"/><path d="M18.3 17.5H5.8"/><path d="m4.2 9.2 7.5 7.5"/>',
}
</script>

<template>
  <svg
    class="icon"
    :width="size"
    :height="size"
    viewBox="0 0 20 20"
    fill="none"
    stroke="currentColor"
    stroke-width="1.5"
    stroke-linecap="square"
    stroke-linejoin="miter"
    aria-hidden="true"
    focusable="false"
    v-html="paths[props.name] || ''"
  />
</template>

<style scoped>
.icon {
  display: block;
  flex: none;
}
</style>

<script setup>
import { computed, ref } from 'vue'

/**
 * Select with a 5-row first page and "load more" footer.
 * Searching always matches the full option list, not just the visible page.
 */
const props = defineProps({
  modelValue: { type: [String, Number, Boolean], default: '' },
  groups: { type: Array, default: () => [] },
  placeholder: { type: String, default: '请选择' },
  clearable: Boolean,
  disabled: Boolean,
  loading: Boolean,
  ariaLabel: { type: String, default: '' },
  pageSize: { type: Number, default: 5 },
})
const emit = defineEmits(['update:modelValue', 'change'])
const query = ref('')
const shown = ref(props.pageSize)

const allOptions = computed(() => props.groups.flatMap(group => group.options || []))
const searching = computed(() => query.value.trim() !== '')
const filtered = computed(() => {
  const text = query.value.trim().toLowerCase()
  if (!text) return allOptions.value
  return allOptions.value.filter(option => String(option.label ?? option.value).toLowerCase().includes(text))
})
const visible = computed(() => {
  const base = searching.value ? filtered.value : filtered.value.slice(0, shown.value)
  if (searching.value) return base
  // Keep the current selection rendered even when it sits beyond the first page.
  const selected = allOptions.value.find(option => option.value === props.modelValue)
  return selected && !base.includes(selected) ? [...base, selected] : base
})
const visibleGroups = computed(() => {
  const set = new Set(visible.value)
  return props.groups
    .map(group => ({ label: group.label || '', options: (group.options || []).filter(option => set.has(option)) }))
    .filter(group => group.options.length)
})
const hasMore = computed(() => !searching.value && shown.value < filtered.value.length)
const remaining = computed(() => Math.max(0, filtered.value.length - shown.value))

function handleQuery(value) {
  const wasSearching = searching.value
  query.value = value
  if (wasSearching && !searching.value) shown.value = props.pageSize
}

function showMore() {
  shown.value += props.pageSize
}

function handleVisible(open) {
  if (!open) {
    query.value = ''
    shown.value = props.pageSize
  }
}
</script>

<template>
  <el-select
    :model-value="modelValue"
    :placeholder="placeholder"
    :clearable="clearable"
    :disabled="disabled"
    :loading="loading"
    :aria-label="ariaLabel"
    filterable
    :filter-method="handleQuery"
    class="lazy-select"
    @update:model-value="emit('update:modelValue', $event)"
    @change="emit('change', $event)"
    @visible-change="handleVisible"
  >
    <template v-for="group in visibleGroups" :key="group.label || 'options'">
      <el-option-group v-if="group.label" :label="group.label">
        <el-option
          v-for="option in group.options"
          :key="option.value"
          :value="option.value"
          :label="option.label"
          :disabled="option.disabled"
        />
      </el-option-group>
      <template v-else>
        <el-option
          v-for="option in group.options"
          :key="option.value"
          :value="option.value"
          :label="option.label"
          :disabled="option.disabled"
        />
      </template>
    </template>

    <template #footer>
      <div v-if="hasMore || filtered.length" class="lazy-select-footer">
        <button
          v-if="hasMore"
          type="button"
          class="lazy-select-more"
          @mousedown.stop.prevent
          @click.stop.prevent="showMore"
        >
          加载更多（剩余 {{ remaining }} 条）
        </button>
        <span v-else-if="searching" class="lazy-select-note">在全部 {{ filtered.length }} 条中搜索</span>
        <span v-else class="lazy-select-note">共 {{ filtered.length }} 条，已全部显示</span>
      </div>
    </template>
  </el-select>
</template>

<style scoped>
.lazy-select-footer {
  padding: 6px 12px;
  border-top: 1px solid var(--rule);
}

.lazy-select-more {
  width: 100%;
  padding: 4px 6px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--accent);
  font-size: 12px;
  cursor: pointer;
}

.lazy-select-more:hover {
  background: var(--accent-soft);
}

.lazy-select-note {
  font-size: 11px;
  color: var(--ink-3);
}
</style>

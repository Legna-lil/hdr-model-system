export function pageCount(total, size) {
  const count = Math.ceil(Number(total || 0) / Number(size || 1))
  return Number.isFinite(count) && count > 1 ? count : 1
}

export function clampPage(page, total, size) {
  const last = pageCount(total, size)
  return Math.min(Math.max(1, Number(page) || 1), last)
}

export function splitModeText(mode) {
  if (mode === 'explicit') return '显式 train/test'
  if (mode === 'auto') return '自动 8/2'
  return '未划分'
}

export function datasetStatusText(dataset) {
  if (dataset?.trainable) return '可训练'
  return dataset?.reasons?.[0] || '数据不足'
}

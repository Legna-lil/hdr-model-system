export function pageCount(total, size) {
  const count = Math.ceil(Number(total || 0) / Number(size || 1))
  return Number.isFinite(count) && count > 1 ? count : 1
}

export function clampPage(page, total, size) {
  const last = pageCount(total, size)
  return Math.min(Math.max(1, Number(page) || 1), last)
}

export function datasetSampleCount(dataset) {
  return dataset.sampleCount ?? dataset.imageCount ??
    dataset.classCounts?.reduce((total, count) => total + count, 0) ??
    ((dataset.trainCount ?? 0) + (dataset.validationCount ?? 0))
}

export function datasetStatusText(dataset) {
  if (dataset?.trainable) return '可训练'
  return dataset?.reasons?.[0] || '数据不足'
}

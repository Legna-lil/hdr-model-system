/**
 * Fine-tuning starts from an already registered model: the architecture comes
 * from that model, while the dataset is chosen freely (cross-dataset transfer
 * is the point, e.g. MNIST weights continuing on EMNIST).
 */
export function resolveBaseModel(baseModel, options, datasetId) {
  if (!baseModel || !options) return null
  const dataset = (options.datasets || []).find(item => item.datasetId === datasetId) || null
  const wanted = String(baseModel.architecture || '').trim().toLowerCase()
  const modelType = (options.modelTypes || []).find(item =>
    String(item.modelType || '').toLowerCase() === wanted ||
    String(item.name || '').toLowerCase() === wanted) || null
  const problems = []
  if (!dataset) problems.push('所选数据集未注册')
  else if (dataset.availability !== 'available') problems.push('所选数据集在本地不可用')
  if (!modelType) {
    problems.push('基础模型的架构未在当前服务注册')
  } else if (dataset) {
    const combo = (options.compatibility || []).find(item =>
      item.datasetId === datasetId && item.modelType === modelType.modelType)
    if (!combo || !combo.compatible) problems.push(`${modelType.name} 与 ${dataset.name} 不是受支持的训练组合`)
  }
  return { dataset, modelType, problems }
}

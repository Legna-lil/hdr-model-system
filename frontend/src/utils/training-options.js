export const validationStrategies = {
  holdout_80_20: '8:2 留出验证',
  holdout_70_30: '7:3 留出验证',
  cross_validation_5: '5 折交叉验证',
}

export function compatibleModels(options, datasetId) {
  if (!options?.datasets.some(d => d.datasetId === datasetId && d.availability === 'available')) return []
  return options.modelTypes.filter(model => model.availability === 'available' &&
    options.compatibility.some(pair => pair.datasetId === datasetId && pair.modelType === model.modelType && pair.compatible))
}

export function validateTrainingParams(params, options) {
  const errors = {}
  const dataset = options?.datasets.find(d => d.datasetId === params.datasetId)
  if (dataset?.availability !== 'available') errors.datasetId = '请选择可用数据集'
  if (dataset?.source === 'upload' && !Object.hasOwn(validationStrategies, params.validationStrategy)) {
    errors.validationStrategy = '请选择验证策略'
  }
  if (!compatibleModels(options, params.datasetId).some(m => m.modelType === params.modelType)) errors.modelType = '请选择与数据集兼容的模型'
  for (const [field, rule] of Object.entries(options?.constraints || {})) {
    const value = params[field]
    if (rule.type === 'string') {
      if (value != null && value !== '' && (typeof value !== 'string' || value.length > rule.maxLength || !new RegExp(rule.pattern).test(value))) errors[field] = field === 'modelName' ? '模型名称格式不符合服务端约束' : '实验名格式不符合服务端约束'
    } else if (typeof value !== 'number' || !Number.isFinite(value) || (rule.type === 'integer' && !Number.isInteger(value)) || value < rule.min || value > rule.max) {
      errors[field] = `请输入 ${rule.min}–${rule.max} 的${rule.type === 'integer' ? '整数' : '数值'}`
    }
  }
  if (!options?.optimizers.includes(params.optimizer)) errors.optimizer = '请选择支持的优化器'
  if (!options?.schedulers.includes(params.scheduler)) errors.scheduler = '请选择支持的调度器'
  return errors
}

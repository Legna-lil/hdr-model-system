const escape = value => {
  const text = value == null ? '' : String(value)
  return /[",\n\r]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

const line = values => values.map(escape).join(',')

export function statisticsCsv(data, scope = 'self') {
  const rows = []
  rows.push(line(['统计范围', scope === 'all' ? '全部用户' : '当前账号']))
  rows.push(line(['统计窗口', '近 7 天（Asia/Shanghai）']))
  rows.push(line(['指标', '数值']))
  rows.push(line(['成功提交', data?.successCount ?? 0]))
  rows.push(line(['失败提交', data?.failureCount ?? 0]))
  rows.push(line(['人工判定正确', data?.verifiedCorrect ?? 0]))
  rows.push(line(['人工判定错误', data?.verifiedIncorrect ?? 0]))
  rows.push(line(['低质样本（置信度 < 0.4）', data?.lowConfidenceCount ?? 0]))
  rows.push('')
  rows.push(line(['日期', '识别次数']))
  for (const [index, date] of (data?.dates || []).entries()) {
    rows.push(line([date, data?.recognitionTrend?.[index] ?? 0]))
  }
  rows.push('')
  rows.push(line(['数字', '出现次数']))
  for (const [digit, count] of (data?.digitDistribution || []).entries()) {
    rows.push(line([digit, count]))
  }
  rows.push('')
  rows.push(line(['模型', '成功提交次数']))
  for (const [index, model] of (data?.modelNames || []).entries()) {
    rows.push(line([model, data?.modelUsage?.[index] ?? 0]))
  }
  return '\ufeff' + rows.join('\r\n') + '\r\n'
}

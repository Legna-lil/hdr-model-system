import test from 'node:test'
import assert from 'node:assert/strict'
import { statisticsCsv } from '../src/utils/statistics-export.js'

const summary = {
  dates: ['2026-11-24', '2026-11-25'],
  recognitionTrend: [3, 0],
  digitDistribution: [1, 2, 0, 0, 0, 0, 0, 0, 0, 0],
  modelNames: ['lenet-mnist-001'],
  modelUsage: [3],
  successCount: 2,
  failureCount: 1,
  verifiedCorrect: 1,
  verifiedIncorrect: 1,
  lowConfidenceCount: 1,
}

test('statistics export includes scope, seven-day trend, digits and models', () => {
  const csv = statisticsCsv(summary, 'all')
  assert.ok(csv.startsWith('\ufeff'))
  assert.match(csv, /统计范围,全部用户/)
  assert.match(csv, /低质样本（置信度 < 0\.4）,1/)
  assert.match(csv, /2026-11-24,3/)
  assert.match(csv, /^7,0$/m)
  assert.match(csv, /lenet-mnist-001,3/)
})

test('statistics export escapes commas and quotes in model names', () => {
  const csv = statisticsCsv({ ...summary, modelNames: ['a,b"c'], modelUsage: [1] })
  assert.match(csv, /"a,b""c",1/)
})

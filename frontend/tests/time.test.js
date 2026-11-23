import test from 'node:test'
import assert from 'node:assert/strict'
import { formatBeijingTime } from '../src/utils/time.js'

test('ISO timestamps with an offset are shown in Beijing time', () => {
  assert.equal(formatBeijingTime('2026-11-23T06:03:04.864705+00:00'), '2026-11-23 14:03:04')
  assert.equal(formatBeijingTime('2026-11-23T14:03:04+08:00'), '2026-11-23 14:03:04')
})

test('SQLite style timestamps are treated as UTC', () => {
  assert.equal(formatBeijingTime('2026-11-23 06:03:04'), '2026-11-23 14:03:04')
})

test('empty, date-only and unparseable values are handled', () => {
  assert.equal(formatBeijingTime(null), '—')
  assert.equal(formatBeijingTime(''), '—')
  assert.equal(formatBeijingTime('2026-11-23'), '2026-11-23')
  assert.equal(formatBeijingTime('未记录'), '未记录')
})

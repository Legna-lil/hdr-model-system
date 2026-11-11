import test from 'node:test'
import assert from 'node:assert/strict'
import { ref } from 'vue'
import { createHistoryLoader, formatHistoryTime } from '../src/utils/recognition-history.js'

function fixture() {
  const requests = []
  const history = ref({ items: [], page: 1, size: 10, total: 0 })
  const loading = ref(false), error = ref('')
  const load = createHistoryLoader((page, size) => new Promise((resolve, reject) => requests.push({ page, size, resolve, reject })), history, loading, error)
  return { history, loading, error, load, requests }
}

test('older history responses cannot replace the requested page or clear its loading state', async () => {
  const f = fixture()
  const first = f.load(1)
  const second = f.load(2)
  f.requests[0].resolve({ items: ['old'], page: 1, size: 10, total: 20 })
  await first
  assert.equal(f.history.value.page, 2)
  assert.equal(f.loading.value, true)
  f.requests[1].resolve({ items: ['new'], page: 2, size: 10, total: 20 })
  await second
  assert.deepEqual(f.history.value.items, ['new'])
  assert.equal(f.loading.value, false)
})

test('stale failures do not overwrite a newer successful history response', async () => {
  const f = fixture()
  const first = f.load(1), second = f.load(2)
  f.requests[1].resolve({ items: ['new'], page: 2, size: 10, total: 20 })
  await second
  f.requests[0].reject(new Error('old error'))
  await first
  assert.equal(f.error.value, '')
  assert.deepEqual(f.history.value.items, ['new'])
})

test('history timestamps from SQLite UTC are shown explicitly in Beijing time', () => {
  assert.equal(formatHistoryTime('2026-11-11 00:30:00'), '2026-11-11 08:30:00')
  assert.equal(formatHistoryTime('2026-11-11 20:30:00'), '2026-11-12 04:30:00')
  assert.equal(formatHistoryTime(null), '—')
  assert.equal(formatHistoryTime('invalid'), '—')
})

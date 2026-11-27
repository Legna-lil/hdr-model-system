import test from 'node:test'
import assert from 'node:assert/strict'
import { useOrderedRecognition } from '../src/composables/useOrderedRecognition.js'

function stroke(points, start, end = start + 50) {
  return { points, start, end }
}

function fixture() {
  const requests = []
  const live = useOrderedRecognition(
    (capture, signal) => new Promise((resolve, reject) => requests.push({ capture, signal, resolve, reject })),
    async strokes => strokes.map(item => item.points),
  )
  return { ...live, requests }
}

test('nearby quick strokes stay together while distant strokes keep their writing order', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const live = fixture()
  live.addStroke(stroke([[235, 55], [242, 95]], 0))
  t.mock.timers.tick(100)
  live.startStroke()
  live.addStroke(stroke([[223, 62], [235, 55]], 120))
  assert.equal(live.groups.value.length, 1)
  t.mock.timers.tick(100)
  live.startStroke()
  live.addStroke(stroke([[20, 30], [34, 90]], 240))
  await Promise.resolve()
  assert.deepEqual(live.requests[0].capture, [[[235, 55], [242, 95]], [[223, 62], [235, 55]]])
  assert.equal(live.groups.value.length, 2)
  t.mock.timers.tick(650)
  await Promise.resolve()
  assert.deepEqual(live.requests[1].capture, [[[20, 30], [34, 90]]])
  live.requests[1].resolve({ prediction: 2 })
  await Promise.resolve()
  live.requests[0].resolve({ prediction: 1 })
  await Promise.resolve()
  assert.deepEqual(live.groups.value.map(group => group.prediction.prediction), [1, 2])
})

test('a pause starts the next digit even when it is written in the same place', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const live = fixture()
  live.addStroke(stroke([[35, 30], [38, 90]], 0))
  t.mock.timers.tick(650)
  await Promise.resolve()
  assert.equal(live.requests.length, 1)
  live.startStroke()
  live.addStroke(stroke([[35, 30], [38, 90]], 800))
  assert.equal(live.groups.value.length, 2)
  assert.equal(live.groups.value[1].strokes.length, 1)
})

test('undo ignores an in-flight preview and recognizes the remaining strokes', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const live = fixture()
  live.addStroke(stroke([[30, 30], [50, 110]], 0))
  live.startStroke()
  live.addStroke(stroke([[28, 70], [60, 70]], 100))
  t.mock.timers.tick(650)
  await Promise.resolve()
  live.undo()
  await Promise.resolve()
  assert.equal(live.requests[0].signal.aborted, true)
  assert.deepEqual(live.requests[1].capture, [[[30, 30], [50, 110]]])
  live.requests[0].resolve({ prediction: 4 })
  await Promise.resolve()
  assert.equal(live.groups.value[0].prediction, null)
  live.requests[1].resolve({ prediction: 1 })
  await Promise.resolve()
  assert.equal(live.groups.value[0].prediction.prediction, 1)
  live.reset()
  assert.equal(live.groups.value.length, 0)
})

test('the ninth digit is rejected without dropping strokes from the eighth', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const live = fixture()
  for (let index = 0; index < 8; index++) {
    assert.equal(live.addStroke(stroke([[40, 30], [40, 90]], index * 800)), true)
  }
  assert.equal(live.addStroke(stroke([[36, 60], [54, 60]], 5700)), true)
  assert.equal(live.addStroke(stroke([[200, 50], [200, 90]], 5800)), false)
  assert.equal(live.groups.value.length, 8)
  assert.equal(live.groups.value[7].strokes.length, 2)
})

test('a failed preview occupies its original position while the next digit resolves', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const live = fixture()
  live.addStroke(stroke([[30, 30], [40, 90]], 0))
  live.addStroke(stroke([[128, 20], [132, 55]], 100))
  live.flushPreviews()
  await Promise.resolve()
  live.requests[0].reject(new Error('preview unavailable'))
  live.requests[1].resolve({ prediction: 0 })
  await Promise.resolve()
  assert.deepEqual(live.groups.value.map(group => group.previewState), ['failed', 'done'])
  assert.equal(live.groups.value[1].prediction.prediction, 0)
})

test('switching models and clearing discard any outstanding preview for the old capture', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const live = fixture()
  live.addStroke(stroke([[25, 35], [28, 92]], 0))
  live.flushPreviews()
  await Promise.resolve()
  live.restartPreviews()
  await Promise.resolve()
  assert.equal(live.requests[0].signal.aborted, true)
  live.requests[0].resolve({ prediction: 7 })
  await Promise.resolve()
  assert.equal(live.groups.value[0].prediction, null)
  live.reset()
  assert.equal(live.requests[1].signal.aborted, true)
  live.requests[1].resolve({ prediction: 1 })
  await Promise.resolve()
  assert.deepEqual(live.groups.value, [])
})

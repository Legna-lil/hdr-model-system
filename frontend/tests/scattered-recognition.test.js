import test from 'node:test'
import assert from 'node:assert/strict'
import axios from 'axios'

Object.defineProperty(globalThis, 'localStorage', {
  configurable: true,
  value: { getItem: () => null },
})

const boxes = [[32, 48, 81, 96], [44, 110, 86, 152]]
const prediction = {
  text: '11',
  digits: boxes.map(box => ({
    prediction: 1,
    confidence: 1,
    probabilities: [0, 1, 0, 0, 0, 0, 0, 0, 0, 0],
    modelId: 'mnist',
    box,
  })),
  modelId: 'mnist',
  historySaved: true,
  recordId: 12,
}
let request
axios.defaults.adapter = async config => {
  request = config
  return { data: { code: 200, data: prediction } }
}
const api = await import('../src/api/index.js')

test('scattered recognition sends the canvas as one image and retains boxes that overlap horizontally', async () => {
  assert.equal(typeof api.predictScatteredDigits, 'function')
  const signal = new AbortController().signal
  const image = new Blob([new Uint8Array([137, 80, 78, 71])], { type: 'image/png' })
  const result = await api.predictScatteredDigits(image, signal)

  assert.equal(request.method, 'post')
  assert.equal(request.url, '/recognition/predict-scattered')
  assert.equal(request.signal, signal)
  assert.deepEqual([...request.data.keys()], ['file'])
  assert.equal(request.data.get('file').name, 'digit.png')
  assert.equal(request.data.get('file').type, 'image/png')
  assert.deepEqual(await request.data.get('file').bytes(), await image.bytes())
  assert.deepEqual(result.digits.map(digit => digit.box), boxes)
})

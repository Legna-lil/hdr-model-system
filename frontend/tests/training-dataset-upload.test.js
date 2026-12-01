import test from 'node:test'
import assert from 'node:assert/strict'
import axios from 'axios'

const requests = []
const datasetId = 'custom_0123456789abcdef0123456789abcdef'
let rejectPreflight = false
Object.defineProperty(globalThis, 'localStorage', {
  configurable: true,
  value: { getItem: () => null },
})
axios.defaults.adapter = async ({ method, url, data }) => {
  requests.push({ method, url, data })
  if (rejectPreflight) return { data: { code: 400, message: '至少需要 11 张有效且不重复的图片' } }
  return { data: { code: 200, data: {
    datasetId: data.get('validateOnly') === 'true' ? null : datasetId,
    name: '手写数字',
    datasetVersion: '0123456789ab',
    classCounts: [0, 5, 0, 0, 0, 0, 0, 6, 0, 0],
    sampleCount: 11,
    duplicateCount: 0,
    previews: [],
  } } }
}
const { uploadTrainingDataset } = await import('../src/api/index.js')
const zip = new File(['archive'], 'digits.ZIP')

test('preflight and import use the same named ZIP and distinct multipart flags', async () => {
  const preview = await uploadTrainingDataset(zip, ' 手写数字 ', true)
  const saved = await uploadTrainingDataset(zip, ' 手写数字 ', false)

  assert.equal(preview.datasetId, null)
  assert.equal(saved.datasetId, datasetId)
  assert.equal(preview.sampleCount, 11)
  assert.deepEqual(preview.classCounts, [0, 5, 0, 0, 0, 0, 0, 6, 0, 0])
  assert.deepEqual(requests.map(({ method, url, data }) => [
    method, url, data.get('file').name, data.get('name'), data.get('validateOnly'),
  ]), [
    ['post', '/training/datasets', 'digits.ZIP', '手写数字', 'true'],
    ['post', '/training/datasets', 'digits.ZIP', '手写数字', 'false'],
  ])
})

test('client rejects an invalid name, file extension, or archive size before uploading', async () => {
  const before = requests.length
  await assert.rejects(uploadTrainingDataset(zip, '  ', true), /名称/)
  await assert.rejects(uploadTrainingDataset(zip, 'a'.repeat(65), true), /名称/)
  await assert.rejects(uploadTrainingDataset(null, '手写数字', true), /ZIP/)
  await assert.rejects(uploadTrainingDataset(new File(['image'], 'digits.png'), '手写数字', true), /ZIP/)
  const tooLarge = new File([new Uint8Array(10 * 1024 * 1024 + 1)], 'digits.zip')
  await assert.rejects(uploadTrainingDataset(tooLarge, '手写数字', true), /10 MiB/)
  assert.equal(requests.length, before)
})

test('preflight surfaces the backend validation message', async () => {
  rejectPreflight = true
  await assert.rejects(uploadTrainingDataset(zip, '手写数字', true), /至少需要 11 张/)
})

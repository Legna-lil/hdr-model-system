import test from 'node:test'
import assert from 'node:assert/strict'
import axios from 'axios'
import { clampPage, datasetSampleCount, datasetStatusText, pageCount } from '../src/utils/dataset-admin.js'

test('page count rounds up and never drops below one page', () => {
  assert.equal(pageCount(0, 60), 1)
  assert.equal(pageCount(1, 60), 1)
  assert.equal(pageCount(60, 60), 1)
  assert.equal(pageCount(61, 60), 2)
  assert.equal(pageCount(120, 60), 2)
  assert.equal(pageCount(undefined, 60), 1)
})

test('page numbers stay inside the available range after deletions', () => {
  assert.equal(clampPage(3, 61, 60), 2)
  assert.equal(clampPage(2, 61, 60), 2)
  assert.equal(clampPage(0, 10, 60), 1)
  assert.equal(clampPage(5, 0, 60), 1)
  assert.equal(clampPage('2', 200, 60), 2)
  assert.equal(clampPage('bad', 200, 60), 1)
})

test('sample totals use the pool count with fallbacks for older response shapes', () => {
  assert.equal(datasetSampleCount({ sampleCount: 0, imageCount: 11 }), 0)
  assert.equal(datasetSampleCount({ sampleCount: 11, classCounts: [3, 9] }), 11)
  assert.equal(datasetSampleCount({ imageCount: 11 }), 11)
  assert.equal(datasetSampleCount({ classCounts: [0, 11] }), 11)
  assert.equal(datasetSampleCount({ trainCount: 8, validationCount: 3 }), 11)
})

test('training status renders a server reason when the pool is too small', () => {
  assert.equal(datasetStatusText({ trainable: true }), '可训练')
  assert.equal(datasetStatusText({ trainable: false, reasons: ['至少需要 11 张图片（当前 3 张）'] }),
    '至少需要 11 张图片（当前 3 张）')
  assert.equal(datasetStatusText({ trainable: false }), '数据不足')
  assert.equal(datasetStatusText(null), '数据不足')
})

test('list, upload, and delete admin images without selecting a split', async () => {
  const requests = []
  Object.defineProperty(globalThis, 'localStorage', {
    configurable: true,
    value: { getItem: () => null },
  })
  axios.defaults.adapter = async ({ method, url, params, data }) => {
    requests.push({ method, url, params, data })
    return { data: { code: 200, data: {} } }
  }
  const { getAdminDatasetImages, uploadAdminDatasetImages, deleteAdminDatasetImages } = await import('../src/api/index.js')
  await getAdminDatasetImages('custom_id', { page: 1, size: 30, label: '7' })
  await uploadAdminDatasetImages('custom_id', { label: 7, files: [new File(['image'], 'digit.png')] })
  await deleteAdminDatasetImages('custom_id', ['digit.png'])

  assert.deepEqual(requests.map(({ method, url }) => [method, url]), [
    ['get', '/admin/datasets/custom_id/images'],
    ['post', '/admin/datasets/custom_id/images'],
    ['delete', '/admin/datasets/custom_id/images'],
  ])
  assert.deepEqual(requests[0].params, { page: 1, size: 30, label: '7' })
  assert.equal(requests[1].data.has('split'), false)
  assert.equal(requests[1].data.get('label'), '7')
  assert.equal(requests[1].data.get('files').name, 'digit.png')
  assert.deepEqual(JSON.parse(requests[2].data), { names: ['digit.png'] })
})

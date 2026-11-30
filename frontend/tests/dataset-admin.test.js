import test from 'node:test'
import assert from 'node:assert/strict'
import { clampPage, datasetStatusText, pageCount, splitModeText } from '../src/utils/dataset-admin.js'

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

test('split mode and training status render the same labels everywhere', () => {
  assert.equal(splitModeText('explicit'), '显式 train/test')
  assert.equal(splitModeText('auto'), '自动 8/2')
  assert.equal(splitModeText('unset'), '未划分')
  assert.equal(datasetStatusText({ trainable: true }), '可训练')
  assert.equal(datasetStatusText({ trainable: false, reasons: ['至少需要 20 张图片（当前 3 张）'] }),
    '至少需要 20 张图片（当前 3 张）')
  assert.equal(datasetStatusText({ trainable: false }), '数据不足')
  assert.equal(datasetStatusText(null), '数据不足')
})

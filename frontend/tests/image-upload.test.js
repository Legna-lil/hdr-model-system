import test from 'node:test'
import assert from 'node:assert/strict'
import { validateUpload, imagePlacement } from '../src/utils/image-upload.js'

test('uploads accept bounded PNG and JPEG files and reject unsupported inputs', () => {
  for (const type of ['image/png', 'image/jpeg']) assert.doesNotThrow(() => validateUpload({ type, size: 100 }))
  for (const file of [{ type: 'image/svg+xml', size: 100 }, { type: 'image/png', size: 0 }, { type: 'image/jpeg', size: 10485761 }]) assert.throws(() => validateUpload(file))
})
test('uploaded images keep aspect ratio and are centered on the square input', () => {
  assert.deepEqual(imagePlacement(640, 320), { x: 0, y: 80, width: 320, height: 160 })
  assert.deepEqual(imagePlacement(100, 200), { x: 80, y: 0, width: 160, height: 320 })
  assert.throws(() => imagePlacement(5000, 100))
  assert.throws(() => imagePlacement(0, 100))
})

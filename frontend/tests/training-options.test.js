import test from 'node:test'
import assert from 'node:assert/strict'
import { compatibleModels, validateTrainingParams } from '../src/utils/training-options.js'

const options = {
  datasets: [{ datasetId: 'sample', availability: 'available' }],
  modelTypes: [{ modelType: 'supported', availability: 'available' }, { modelType: 'incompatible', availability: 'available' }],
  compatibility: [{ datasetId: 'sample', modelType: 'supported', compatible: true }],
  optimizers: ['sgd'], schedulers: ['none'],
  constraints: { epochs: { type: 'integer', min: 2, max: 7 }, learningRate: { type: 'number', min: 0.01, max: 0.2 },
    experimentName: { type: 'string', pattern: '^[A-Za-z0-9_-]{1,8}$', maxLength: 8 } },
}
const params = { datasetId: 'sample', modelType: 'supported', epochs: 3, learningRate: 0.02, optimizer: 'sgd', scheduler: 'none' }

test('only available compatible registered models can be selected', () => {
  assert.deepEqual(compatibleModels(options, 'sample').map(m => m.modelType), ['supported'])
  assert.deepEqual(compatibleModels(options, 'unknown'), [])
  assert.ok(validateTrainingParams({ ...params, modelType: 'incompatible' }, options).modelType)
  assert.ok(validateTrainingParams({ ...params, datasetId: 'unknown' }, options).datasetId)
})

test('validation follows server ranges and rejects malformed values', () => {
  assert.deepEqual(validateTrainingParams(params, options), {})
  for (const epochs of [1, 8, 2.5, null, true]) assert.ok(validateTrainingParams({ ...params, epochs }, options).epochs)
  assert.ok(validateTrainingParams({ ...params, learningRate: NaN }, options).learningRate)
  assert.ok(validateTrainingParams({ ...params, optimizer: 'adam' }, options).optimizer)
  assert.ok(validateTrainingParams({ ...params, experimentName: '../bad' }, options).experimentName)
  assert.ok(validateTrainingParams(params, null).datasetId)
})

test('uploaded datasets require one of the supported validation strategies', () => {
  const uploaded = { ...options, datasets: [{ ...options.datasets[0], source: 'upload' }] }
  for (const validationStrategy of ['holdout_80_20', 'holdout_70_30', 'cross_validation_5']) {
    assert.deepEqual(validateTrainingParams({ ...params, validationStrategy }, uploaded), {})
  }
  assert.ok(validateTrainingParams(params, uploaded).validationStrategy)
  assert.ok(validateTrainingParams({ ...params, validationStrategy: 'arbitrary' }, uploaded).validationStrategy)
  assert.deepEqual(validateTrainingParams(params, options), {})
})

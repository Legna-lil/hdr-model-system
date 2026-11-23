import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveBaseModel } from '../src/utils/training-start.js'

const options = {
  datasets: [
    { datasetId: 'mnist', name: 'MNIST', availability: 'available' },
    { datasetId: 'emnist', name: 'EMNIST Digits', availability: 'available' },
    { datasetId: 'emnist-letters', name: 'EMNIST Letters', availability: 'available' },
  ],
  modelTypes: [
    { modelType: 'lenet', name: 'LeNet', availability: 'available' },
  ],
  compatibility: [
    { datasetId: 'mnist', modelType: 'lenet', compatible: true, reasons: [] },
    { datasetId: 'emnist', modelType: 'lenet', compatible: true, reasons: [] },
    { datasetId: 'emnist-letters', modelType: 'lenet', compatible: false, reasons: ['类别数不一致'] },
  ],
}

const base = (overrides = {}) => ({
  id: 'lenet-mnist-001',
  name: 'LeNet-MNIST',
  architecture: 'lenet',
  datasetId: 'mnist',
  ...overrides,
})

test('historical and online model ids both resolve to the architecture', () => {
  const historical = resolveBaseModel(base(), options, 'mnist')
  assert.equal(historical.modelType.modelType, 'lenet')
  assert.deepEqual(historical.problems, [])

  const online = resolveBaseModel(base({ id: 'model-train_0123', architecture: 'LeNet' }), options, 'mnist')
  assert.equal(online.modelType.modelType, 'lenet')
})

test('a model trained on another dataset may fine-tune the chosen one', () => {
  const crossDataset = resolveBaseModel(base({ datasetId: 'mnist' }), options, 'emnist')
  assert.equal(crossDataset.dataset.datasetId, 'emnist')
  assert.equal(crossDataset.modelType.modelType, 'lenet')
  assert.deepEqual(crossDataset.problems, [])
})

test('unknown datasets and unsupported dataset/architecture pairs are reported', () => {
  assert.match(resolveBaseModel(base(), options, 'fashion').problems[0], /未注册/)
  assert.match(resolveBaseModel(base(), options, 'emnist-letters').problems[0], /不是受支持的训练组合/)
})

test('unknown architecture is reported', () => {
  const result = resolveBaseModel(base({ architecture: 'resnet' }), options, 'mnist')
  assert.equal(result.modelType, null)
  assert.match(result.problems.join(' '), /架构未在当前服务注册/)
})

test('missing base model resolves to null', () => {
  assert.equal(resolveBaseModel(null, options, 'mnist'), null)
})

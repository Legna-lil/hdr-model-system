import test from 'node:test'
import assert from 'node:assert/strict'
import { cancellationErrors } from '../src/utils/auth-validation.js'

test('account cancellation requires current password and explicit typed confirmation', () => {
  assert.ok(cancellationErrors({ password: '', confirmation: '注销' }).password)
  assert.ok(cancellationErrors({ password: ' '.repeat(6), confirmation: '注销' }).password)
  assert.ok(cancellationErrors({ password: '中'.repeat(25), confirmation: '注销' }).password)
  assert.ok(cancellationErrors({ password: 'fixture', confirmation: '退出' }).confirmation)
  assert.deepEqual(cancellationErrors({ password: ' fixture ', confirmation: '注销' }), {})
})

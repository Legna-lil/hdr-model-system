import test from 'node:test'
import assert from 'node:assert/strict'
import { passwordChangeErrors } from '../src/utils/auth-validation.js'

test('password change requires original password, a valid different new password, and confirmation', () => {
  const valid = { oldPassword: 'old-pass', newPassword: ' new-pass ', confirmPassword: ' new-pass ' }
  assert.deepEqual(passwordChangeErrors(valid), {})
  assert.ok(passwordChangeErrors({ ...valid, oldPassword: '' }).oldPassword)
  for (const value of ['123', '      ', '字'.repeat(25), 'old-pass']) assert.ok(passwordChangeErrors({ ...valid, newPassword: value }).newPassword)
  assert.ok(passwordChangeErrors({ ...valid, confirmPassword: 'new-pass' }).confirmPassword)
})

import test from 'node:test'
import assert from 'node:assert/strict'
import { passwordError, tokenExpiry, safeRedirect } from '../src/utils/auth-validation.js'

test('registration password rules agree with backend without trimming passwords', () => {
  for (const value of ['', '      ', '12345', 'a'.repeat(65), '字'.repeat(25)]) assert.ok(passwordError(value))
  for (const value of ['abc123', '  abc123 ', '字'.repeat(24)]) assert.equal(passwordError(value), '')
})
test('expiry and redirect handling reject malformed data and external redirects', () => {
  const payload = Buffer.from(JSON.stringify({ exp: 2000000000 })).toString('base64url')
  assert.equal(tokenExpiry(`header.${payload}.signature`), 2000000000000)
  assert.equal(tokenExpiry('invalid'), null)
  for (const target of ['https://example.com', '//example.com', '/\\example.com', '/login', '/register']) assert.equal(safeRedirect(target), '/dashboard')
  assert.equal(safeRedirect('/monitor?task=1'), '/monitor?task=1')
})

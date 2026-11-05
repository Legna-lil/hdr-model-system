import test from 'node:test'
import assert from 'node:assert/strict'
import { createAuthSession } from '../src/utils/auth-session.js'

function fixture(fetchUser) {
  const data = new Map([['hdr_user', '{"role":"ADMIN"}']])
  const storage = { getItem: key => data.get(key) ?? null, setItem: (k, v) => data.set(k, v), removeItem: k => data.delete(k) }
  let expire
  const auth = createAuthSession({ storage, fetchUser, now: () => 1000, setTimer: fn => { expire = fn }, clearTimer: () => {} })
  const token = 'h.' + Buffer.from(JSON.stringify({ exp: 100 })).toString('base64url') + '.s'
  return { auth, storage, token, expire: () => expire() }
}

test('local user cache is not identity; server user is required and expiry clears the session', async () => {
  const f = fixture(async () => ({ username: 'verified', role: 'USER' }))
  assert.equal(f.auth.user.value, null)
  assert.equal(await f.auth.ensureUser(), null)
  f.auth.setToken(f.token)
  assert.equal(f.storage.getItem('hdr_user'), null)
  assert.equal((await f.auth.ensureUser()).role, 'USER')
  f.expire()
  assert.equal(f.auth.user.value, null)
  assert.equal(f.auth.getToken(), null)
})

test('logout prevents a pending identity response from restoring the user', async () => {
  let resolve
  const f = fixture(() => new Promise(r => { resolve = r }))
  f.auth.setToken(f.token)
  const pending = f.auth.ensureUser()
  f.auth.clear()
  resolve({ username: 'old-user' })
  await assert.rejects(pending)
  assert.equal(f.auth.user.value, null)
  f.auth.setToken(f.token + 'new')
  f.auth.clear(f.token)
  assert.equal(f.auth.getToken(), f.token + 'new')
})

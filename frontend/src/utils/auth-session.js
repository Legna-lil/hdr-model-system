import { ref } from 'vue'
import { tokenExpiry } from './auth-validation.js'

export function createAuthSession({ storage, fetchUser, now = Date.now, setTimer = setTimeout, clearTimer = clearTimeout }) {
  const user = ref(null)
  let timer, pending, revision = 0
  const getToken = () => storage.getItem('hdr_token')
  function reset() {
    revision++
    clearTimer(timer)
    timer = undefined
    pending = null
    user.value = null
    storage.removeItem('hdr_user') // Discard the old, unverified user cache.
  }
  function clear(expectedToken) {
    if (expectedToken !== undefined && getToken() !== expectedToken) return
    reset()
    storage.removeItem('hdr_token')
  }
  function setToken(token) {
    reset()
    storage.setItem('hdr_token', token)
  }
  async function ensureUser() {
    const token = getToken()
    const expires = tokenExpiry(token || '')
    if (!token || expires === null || expires <= now()) { clear(token); return null }
    if (pending?.token === token) return pending.promise
    const current = revision
    const promise = fetchUser().then(info => {
      if (current !== revision || getToken() !== token) throw new Error('登录状态已变化，请重试')
      if (expires <= now()) { clear(token); throw new Error('登录已过期，请重新登录') }
      user.value = info
      clearTimer(timer)
      timer = setTimer(() => clear(token), Math.min(expires - now(), 2147483647))
      return info
    }).finally(() => { if (pending?.promise === promise) pending = null })
    pending = { token, promise }
    return promise
  }
  return { user, getToken, setToken, clear, reset, ensureUser }
}

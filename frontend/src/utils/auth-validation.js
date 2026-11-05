export function passwordError(value) {
  if (typeof value !== 'string' || !value.trim() || value.length < 6 || value.length > 64) return '密码需为 6–64 位，不能全部为空白'
  if (new TextEncoder().encode(value).length > 72) return '密码 UTF-8 编码不能超过 72 字节'
  return ''
}

export function passwordChangeErrors(form) {
  const errors = {}
  if (!form.oldPassword?.trim()) errors.oldPassword = '请输入原密码'
  const invalid = passwordError(form.newPassword)
  if (invalid) errors.newPassword = invalid
  else if (form.newPassword === form.oldPassword) errors.newPassword = '新密码不能与原密码相同'
  if (!form.confirmPassword || form.confirmPassword !== form.newPassword) errors.confirmPassword = '两次输入的新密码不一致'
  return errors
}

export function cancellationErrors(form) {
  const errors = {}
  if (typeof form.password !== 'string' || !form.password.trim() || new TextEncoder().encode(form.password).length > 72) errors.password = '请输入有效的当前密码（UTF-8 不超过 72 字节）'
  if (form.confirmation !== '注销') errors.confirmation = '请输入“注销”确认此操作'
  return errors
}

export function tokenExpiry(token) {
  try {
    const { exp } = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')))
    return typeof exp === 'number' && Number.isFinite(exp) ? exp * 1000 : null
  } catch { return null }
}

export function safeRedirect(target) {
  return typeof target === 'string' && target.startsWith('/') && !target.startsWith('//') && !target.includes('\\') &&
    !/^\/(login|register)(?:[/?#]|$)/.test(target) ? target : '/dashboard'
}

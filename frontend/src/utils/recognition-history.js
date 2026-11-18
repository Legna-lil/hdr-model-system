export function createHistoryLoader(fetcher, history, loading, error) {
  let sequence = 0
  return async function load(page = history.value.page) {
    const current = ++sequence
    history.value.page = page
    loading.value = true
    error.value = ''
    try {
      const value = await fetcher(page, history.value.size)
      if (current === sequence) history.value = value
    } catch (e) {
      if (current === sequence) error.value = e.message
    } finally {
      if (current === sequence) loading.value = false
    }
  }
}

export function createModelNameLookup(models) {
  const names = new Map((models ?? []).map(model => [model.id, model.name]))
  return id => names.get(id) || id
}

export function formatHistoryTime(value) {
  if (!value) return '—'
  // SQLite CURRENT_TIMESTAMP is UTC; retain that meaning for existing rows.
  const date = new Date(value.replace(' ', 'T') + 'Z')
  if (!Number.isFinite(date.getTime())) return '—'
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
  }).formatToParts(date)
  const part = type => parts.find(p => p.type === type).value
  return `${part('year')}-${part('month')}-${part('day')} ${part('hour')}:${part('minute')}:${part('second')}`
}

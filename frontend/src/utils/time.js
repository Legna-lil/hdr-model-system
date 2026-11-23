const formatter = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit',
  hourCycle: 'h23',
})

/**
 * Render backend timestamps in Beijing time with seconds.
 * ISO strings carry their offset; SQLite-style "YYYY-MM-DD HH:MM:SS" is UTC.
 * Date-only values and unparseable text are returned as-is.
 */
export function formatBeijingTime(value) {
  if (value === null || value === undefined || value === '') return '—'
  const raw = String(value).trim()
  if (/^\d{4}-\d{2}-\d{2}$/.test(raw)) return raw
  const iso = raw.includes('T') ? raw : raw.replace(' ', 'T')
  const zoned = /(?:Z|[+-]\d{2}:?\d{2})$/i.test(iso)
  const date = new Date(zoned ? iso : iso + 'Z')
  if (!Number.isFinite(date.getTime())) return raw
  const parts = formatter.formatToParts(date)
  const part = type => parts.find(item => item.type === type)?.value || ''
  return `${part('year')}-${part('month')}-${part('day')} ${part('hour')}:${part('minute')}:${part('second')}`
}

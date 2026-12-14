const moneyFormatters = new Map<string, Intl.NumberFormat>()

export const CURRENCIES = ['UAH', 'USD', 'EUR', 'PLN', 'GBP', 'CZK', 'CHF', 'CAD', 'JPY', 'TRY', 'HUF', 'RON', 'SEK', 'NOK', 'DKK']

export const CURRENCY_SYMBOL: Record<string, string> = { UAH: '₴', USD: '$', EUR: '€', PLN: 'zł', GBP: '£' }

function formatter(currency: string, fraction: number) {
  const key = currency + fraction
  let f = moneyFormatters.get(key)
  if (!f) {
    try {
      f = new Intl.NumberFormat('uk-UA', {
        style: 'currency',
        currency,
        currencyDisplay: 'narrowSymbol',
        minimumFractionDigits: fraction,
        maximumFractionDigits: fraction,
      })
    } catch {
      f = new Intl.NumberFormat('uk-UA', { minimumFractionDigits: fraction, maximumFractionDigits: fraction })
    }
    moneyFormatters.set(key, f)
  }
  return f
}

/** 1 234,50 ₴ — копійки показуються лише якщо вони є. */
export function money(amount: number | null | undefined, currency = 'UAH', opts: { signed?: boolean; whole?: boolean } = {}) {
  const v = Number(amount ?? 0)
  const fraction = opts.whole || Number.isInteger(Math.round(v * 100) / 100) ? 0 : 2
  const s = formatter(currency, fraction).format(Math.abs(v)).replace(/грн\.?/, '₴')
  const sign = v < 0 ? '−' : opts.signed && v > 0 ? '+' : ''
  return sign + s
}

/** Компактний формат для осей графіків: 12,5 тис. */
export function compact(v: number) {
  if (Math.abs(v) >= 1_000_000) return (v / 1_000_000).toLocaleString('uk-UA', { maximumFractionDigits: 1 }) + ' млн'
  if (Math.abs(v) >= 1000) return (v / 1000).toLocaleString('uk-UA', { maximumFractionDigits: 1 }) + ' тис'
  return v.toLocaleString('uk-UA', { maximumFractionDigits: 0 })
}

export function percent(v: number | null | undefined, digits = 0) {
  if (v === null || v === undefined || Number.isNaN(v)) return '—'
  return v.toLocaleString('uk-UA', { maximumFractionDigits: digits, minimumFractionDigits: digits }) + '%'
}

export function parseISODate(s: string): Date {
  const [y, m, d] = s.split('-').map(Number)
  return new Date(y, m - 1, d)
}

export function toISODate(d: Date): string {
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  return `${y}-${m}-${day}`
}

export function todayISO() {
  return toISODate(new Date())
}

export function addDays(iso: string, days: number) {
  const d = parseISODate(iso)
  d.setDate(d.getDate() + days)
  return toISODate(d)
}

export function startOfMonth(d = new Date()) {
  return toISODate(new Date(d.getFullYear(), d.getMonth(), 1))
}

export function endOfMonth(d = new Date()) {
  return toISODate(new Date(d.getFullYear(), d.getMonth() + 1, 0))
}

const dayMonth = new Intl.DateTimeFormat('uk-UA', { day: 'numeric', month: 'short' })
const dayMonthYear = new Intl.DateTimeFormat('uk-UA', { day: 'numeric', month: 'short', year: 'numeric' })
const monthYear = new Intl.DateTimeFormat('uk-UA', { month: 'long', year: 'numeric' })
const monthShort = new Intl.DateTimeFormat('uk-UA', { month: 'short' })
const dateTime = new Intl.DateTimeFormat('uk-UA', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })

export function formatDate(iso: string | null | undefined, withYear?: boolean) {
  if (!iso) return '—'
  const d = iso.length > 10 ? new Date(iso) : parseISODate(iso)
  const sameYear = d.getFullYear() === new Date().getFullYear()
  return (withYear || !sameYear ? dayMonthYear : dayMonth).format(d).replace(' р.', '')
}

export function formatDateTime(iso: string | null | undefined) {
  if (!iso) return '—'
  return dateTime.format(new Date(iso))
}

export function formatMonth(ym: string) {
  const [y, m] = ym.split('-').map(Number)
  const s = monthYear.format(new Date(y, m - 1, 1)).replace(' р.', '')
  return s.charAt(0).toUpperCase() + s.slice(1)
}

export function formatPeriodLabel(period: string, granularity: string) {
  if (granularity === 'month') {
    const [y, m] = period.split('-').map(Number)
    const s = monthShort.format(new Date(y, m - 1, 1)).replace('.', '')
    return s.charAt(0).toUpperCase() + s.slice(1) + (y !== new Date().getFullYear() ? ` ${String(y).slice(2)}` : '')
  }
  return dayMonth.format(parseISODate(period)).replace('.', '')
}

export function relativeDay(iso: string) {
  const today = todayISO()
  if (iso === today) return 'Сьогодні'
  if (iso === addDays(today, -1)) return 'Вчора'
  return formatDate(iso)
}

export function timeAgo(iso: string) {
  const diff = (Date.now() - new Date(iso).getTime()) / 1000
  if (diff < 60) return 'щойно'
  if (diff < 3600) return `${Math.floor(diff / 60)} хв тому`
  if (diff < 86400) return `${Math.floor(diff / 3600)} год тому`
  if (diff < 86400 * 7) return `${Math.floor(diff / 86400)} дн тому`
  return formatDate(iso)
}

export function plural(n: number, one: string, few: string, many: string) {
  const a = Math.abs(n) % 100
  const b = a % 10
  if (a > 10 && a < 20) return many
  if (b > 1 && b < 5) return few
  if (b === 1) return one
  return many
}

export function initials(name: string) {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((p) => p[0]?.toUpperCase())
    .join('')
}

const AVATAR_COLORS = ['#0b8a7a', '#2f6fdf', '#a855f7', '#e11d74', '#ea7a0b', '#0891b2', '#65a30d', '#7c3aed', '#dc2626', '#0d9488']

export function colorFor(seed: string) {
  let h = 0
  for (let i = 0; i < seed.length; i++) h = (h * 31 + seed.charCodeAt(i)) | 0
  return AVATAR_COLORS[Math.abs(h) % AVATAR_COLORS.length]
}

export const KIND_LABEL: Record<string, string> = {
  TRIP: 'Подорож',
  EVENT: 'Подія',
  HOUSEHOLD: 'Спільне житло',
  OTHER: 'Інше',
}

export const SPLIT_LABEL: Record<string, string> = {
  EQUAL: 'Порівну',
  EXACT: 'Точні суми',
  PERCENT: 'Відсотки',
  SHARES: 'Частки',
}

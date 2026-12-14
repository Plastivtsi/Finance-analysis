import type { TokenResponse } from './types'

/** Помилка API у форматі application/problem+json (RFC 7807). */
export class ApiError extends Error {
  status: number
  code: string
  title: string
  detail: string
  errors: Record<string, string[]>
  traceId?: string
  retryAfterSeconds?: number

  constructor(status: number, body: Partial<ProblemBody> | null) {
    const detail = body?.detail || body?.title || defaultMessage(status)
    super(detail)
    this.status = status
    this.code = body?.code || `HTTP_${status}`
    this.title = body?.title || 'Помилка'
    this.detail = detail
    this.errors = body?.errors || {}
    this.traceId = body?.traceId
    this.retryAfterSeconds = body?.retryAfterSeconds
  }

  fieldError(field: string): string | undefined {
    return this.errors[field]?.[0]
  }
}

interface ProblemBody {
  type: string
  title: string
  status: number
  code: string
  detail: string
  instance: string
  traceId: string
  errors: Record<string, string[]>
  retryAfterSeconds: number
}

function defaultMessage(status: number) {
  if (status === 0) return 'Немає з’єднання з сервером. Перевірте мережу.'
  if (status === 429) return 'Забагато запитів. Спробуйте трохи пізніше.'
  if (status >= 500) return 'Сервер тимчасово недоступний. Спробуйте ще раз.'
  return 'Не вдалося виконати запит.'
}

// ------------------------------------------------------------------ токени

let accessToken: string | null = null
let refreshPromise: Promise<TokenResponse | null> | null = null
let onSessionExpired: (() => void) | null = null
let onTokenRefreshed: ((t: TokenResponse) => void) | null = null

const SESSION_HINT = 'sw-session'

/** Підказка «можливо, є refresh-cookie» (сам cookie httpOnly і з JS не видно) — щоб не робити зайвий запит гостям. */
export function hasSessionHint() {
  try {
    return localStorage.getItem(SESSION_HINT) === '1'
  } catch {
    return true
  }
}

function setSessionHint(on: boolean) {
  try {
    if (on) localStorage.setItem(SESSION_HINT, '1')
    else localStorage.removeItem(SESSION_HINT)
  } catch {
    /* приватний режим браузера */
  }
}

export function setAccessToken(token: string | null) {
  accessToken = token
  setSessionHint(!!token)
}

export function configureSession(handlers: {
  onExpired: () => void
  onRefreshed: (t: TokenResponse) => void
}) {
  onSessionExpired = handlers.onExpired
  onTokenRefreshed = handlers.onRefreshed
}

/** Оновлення access-токена через httpOnly refresh-cookie. Single-flight: паралельні 401 чекають один запит. */
export function refreshSession(): Promise<TokenResponse | null> {
  if (!refreshPromise) {
    refreshPromise = fetch('/api/auth/refresh', { method: 'POST', credentials: 'same-origin' })
      .then(async (r) => {
        if (!r.ok) {
          setSessionHint(false)
          return null
        }
        const t = (await r.json()) as TokenResponse
        accessToken = t.accessToken
        setSessionHint(true)
        onTokenRefreshed?.(t)
        return t
      })
      .catch(() => null)
      .finally(() => {
        setTimeout(() => (refreshPromise = null), 0)
      })
  }
  return refreshPromise
}

// ------------------------------------------------------------------ запити

export interface RequestOptions {
  method?: string
  body?: unknown
  headers?: Record<string, string>
  query?: Record<string, string | number | boolean | null | undefined>
  /** false — запит без Authorization (публічні ендпоінти) */
  auth?: boolean
  signal?: AbortSignal
}

export function buildUrl(path: string, query?: RequestOptions['query']) {
  if (!query) return path
  const params = new URLSearchParams()
  for (const [k, v] of Object.entries(query)) {
    if (v !== undefined && v !== null && v !== '') params.set(k, String(v))
  }
  const qs = params.toString()
  return qs ? `${path}?${qs}` : path
}

async function doFetch(path: string, opts: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json', ...opts.headers }
  if (opts.body !== undefined) headers['Content-Type'] = 'application/json'
  if (opts.auth !== false && accessToken) headers.Authorization = `Bearer ${accessToken}`
  try {
    return await fetch(buildUrl(path, opts.query), {
      method: opts.method || 'GET',
      headers,
      body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined,
      credentials: 'same-origin',
      signal: opts.signal,
    })
  } catch (e) {
    if ((e as Error).name === 'AbortError') throw e
    throw new ApiError(0, null)
  }
}

export async function apiResponse(path: string, opts: RequestOptions = {}): Promise<Response> {
  let res = await doFetch(path, opts)
  if (res.status === 401 && opts.auth !== false && !path.startsWith('/api/auth/')) {
    const refreshed = await refreshSession()
    if (refreshed) {
      res = await doFetch(path, opts)
    } else {
      onSessionExpired?.()
    }
  }
  if (!res.ok) {
    let body: Partial<ProblemBody> | null = null
    try {
      body = await res.json()
    } catch {
      body = null
    }
    throw new ApiError(res.status, body)
  }
  return res
}

export async function api<T>(path: string, opts: RequestOptions = {}): Promise<T> {
  const res = await apiResponse(path, opts)
  if (res.status === 204) return undefined as T
  const text = await res.text()
  return (text ? JSON.parse(text) : undefined) as T
}

/** Завантаження файлу (CSV) з авторизацією. */
export async function download(path: string, query?: RequestOptions['query']) {
  const res = await apiResponse(path, { query, headers: { Accept: 'text/csv' } })
  const blob = await res.blob()
  const cd = res.headers.get('Content-Disposition') || ''
  const match = /filename\*=UTF-8''([^;]+)|filename="?([^";]+)"?/i.exec(cd)
  const name = match ? decodeURIComponent(match[1] || match[2]) : 'spendwise.csv'
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = name
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) return crypto.randomUUID()
  return 'k-' + Math.random().toString(36).slice(2) + Date.now().toString(36)
}

export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) {
    const first = Object.values(e.errors)[0]?.[0]
    return first && e.code === 'VALIDATION_FAILED' ? first : e.detail
  }
  if (e instanceof Error) return e.message
  return 'Сталася помилка'
}

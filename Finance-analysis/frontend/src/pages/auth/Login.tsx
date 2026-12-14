import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { Eye, EyeOff, LogIn, MailWarning } from 'lucide-react'
import { ApiError, api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { Avatar, Button, Field, Input } from '@/components/ui'

const DEMO = [
  { email: 'andriana@spendwise.demo', name: 'Андріана Коваль', note: 'особисті витрати, бюджет, 2 групи' },
  { email: 'andrii@spendwise.demo', name: 'Андрій Мельник', note: 'адмін групи «Карпати 2026»' },
  { email: 'lev@spendwise.demo', name: 'Лев Ткаченко', note: 'очікує підтвердження переказу' },
  { email: 'admin@spendwise.demo', name: 'Адміністратор', note: 'метрики ML, користувачі', password: 'Admin1234!' },
]

export default function Login() {
  const { login } = useAuth()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [show, setShow] = useState(false)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)

  const next = params.get('next')

  const doLogin = async (em: string, pw: string) => {
    setLoading(true)
    setError(null)
    try {
      const u = await login(em, pw)
      toast.success(`Вітаємо, ${u.displayName.split(' ')[0]}!`)
      navigate(next && next.startsWith('/') && !next.startsWith('//') ? next : '/', { replace: true })
    } catch (e) {
      if (e instanceof ApiError) setError(e)
      else toast.error(errorMessage(e))
    } finally {
      setLoading(false)
    }
  }

  const resend = async () => {
    try {
      await api('/api/auth/resend-verification', { method: 'POST', body: { email }, auth: false })
      toast.success('Лист надіслано повторно', { description: 'Перевірте пошту (або «Тестову пошту» у демо-режимі).' })
    } catch (e) {
      toast.error(errorMessage(e))
    }
  }

  return (
    <div className="animate-pop-in">
      <h2 className="text-[28px] font-extrabold">З поверненням</h2>
      <p className="mt-1.5 text-sm text-muted">Увійдіть, щоб продовжити облік витрат.</p>

      <form
        className="mt-8 space-y-4"
        onSubmit={(e) => {
          e.preventDefault()
          doLogin(email, password)
        }}
      >
        <Field label="Електронна пошта" htmlFor="email">
          <Input
            id="email"
            type="email"
            autoComplete="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            placeholder="you@example.com"
            required
            autoFocus
          />
        </Field>
        <Field
          label={
            <span className="flex items-center justify-between">
              Пароль
              <Link to="/forgot-password" className="text-[13px] font-normal text-primary hover:underline">
                Забули пароль?
              </Link>
            </span>
          }
          htmlFor="password"
        >
          <div className="relative">
            <Input
              id="password"
              type={show ? 'text' : 'password'}
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
              className="pr-10"
            />
            <button
              type="button"
              onClick={() => setShow((s) => !s)}
              className="absolute right-2 top-1/2 -translate-y-1/2 rounded-md p-1.5 text-muted hover:text-text cursor-pointer"
              aria-label={show ? 'Сховати пароль' : 'Показати пароль'}
            >
              {show ? <EyeOff className="size-4" /> : <Eye className="size-4" />}
            </button>
          </div>
        </Field>

        {error && (
          <div className="rounded-xl border border-danger/30 bg-danger-soft px-3.5 py-3 text-sm text-danger" role="alert">
            {error.code === 'EMAIL_NOT_VERIFIED' ? (
              <div className="flex gap-2.5">
                <MailWarning className="mt-0.5 size-4 shrink-0" />
                <div>
                  {error.detail}{' '}
                  <button type="button" onClick={resend} className="font-semibold underline cursor-pointer">
                    Надіслати лист ще раз
                  </button>
                </div>
              </div>
            ) : (
              error.detail
            )}
          </div>
        )}

        <Button type="submit" size="lg" className="w-full" loading={loading} icon={<LogIn className="size-4" />}>
          Увійти
        </Button>
      </form>

      <p className="mt-6 text-center text-sm text-muted">
        Ще немає акаунта?{' '}
        <Link to={`/register${next ? `?next=${encodeURIComponent(next)}` : ''}`} className="font-semibold text-primary hover:underline">
          Зареєструватися
        </Link>
      </p>

      <div className="mt-8 rounded-2xl border border-dashed border-border-strong p-4">
        <div className="mb-3 flex items-center justify-between">
          <span className="text-[13px] font-semibold">Демо-акаунти</span>
          <span className="text-xs text-muted">пароль: Demo1234!</span>
        </div>
        <div className="grid gap-1.5">
          {DEMO.map((d) => (
            <button
              key={d.email}
              type="button"
              disabled={loading}
              onClick={() => {
                setEmail(d.email)
                setPassword(d.password || 'Demo1234!')
                doLogin(d.email, d.password || 'Demo1234!')
              }}
              className="flex items-center gap-3 rounded-xl px-2 py-1.5 text-left transition-colors hover:bg-surface-2 cursor-pointer disabled:opacity-50"
            >
              <Avatar name={d.name} size={30} />
              <span className="min-w-0 flex-1">
                <span className="block truncate text-sm font-medium">{d.name}</span>
                <span className="block truncate text-xs text-muted">{d.note}</span>
              </span>
              <LogIn className="size-4 text-muted" />
            </button>
          ))}
        </div>
      </div>
    </div>
  )
}

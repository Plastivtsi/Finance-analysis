import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { CheckCircle2, MailCheck, UserPlus } from 'lucide-react'
import clsx from 'clsx'
import { ApiError, api, errorMessage } from '@/lib/api'
import { CURRENCIES } from '@/lib/format'
import { Button, Field, Input, Select } from '@/components/ui'
import { toast } from 'sonner'

function strength(p: string) {
  let s = 0
  if (p.length >= 8) s++
  if (p.length >= 12) s++
  if (/[a-zа-яіїєґ]/i.test(p) && /\d/.test(p)) s++
  if (/[^\p{L}\d]/u.test(p)) s++
  if (/[A-ZА-ЯІЇЄҐ]/.test(p) && /[a-zа-яіїєґ]/.test(p)) s++
  return Math.min(4, s)
}

export default function Register() {
  const [params] = useSearchParams()
  const [form, setForm] = useState({ displayName: '', email: '', password: '', preferredCurrency: 'UAH' })
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [loading, setLoading] = useState(false)
  const [done, setDone] = useState<string | null>(null)
  const s = strength(form.password)

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setLoading(true)
    setErrors({})
    try {
      await api('/api/auth/register', { method: 'POST', body: form, auth: false })
      setDone(form.email)
    } catch (err) {
      if (err instanceof ApiError && Object.keys(err.errors).length) {
        const fe: Record<string, string> = {}
        for (const [k, v] of Object.entries(err.errors)) fe[k] = v[0]
        setErrors(fe)
      } else if (err instanceof ApiError && err.code === 'EMAIL_ALREADY_REGISTERED') {
        setErrors({ email: err.detail })
      } else toast.error(errorMessage(err))
    } finally {
      setLoading(false)
    }
  }

  if (done) {
    return (
      <div className="animate-pop-in text-center">
        <div className="mx-auto mb-5 grid size-16 place-items-center rounded-3xl bg-primary-soft text-primary">
          <MailCheck className="size-8" />
        </div>
        <h2 className="text-2xl font-extrabold">Перевірте пошту</h2>
        <p className="mt-2 text-sm text-muted">
          Ми надіслали лист на <b className="text-text">{done}</b>. Перейдіть за посиланням, щоб підтвердити адресу.
        </p>
        <div className="mt-6 rounded-2xl bg-surface-2 p-4 text-left text-[13px] text-text-2">
          У демо-режимі листи не виходять за межі застосунку — їх можна відкрити в розділі «Тестова пошта».
        </div>
        <div className="mt-6 grid gap-2">
          <Link to={`/mailbox?email=${encodeURIComponent(done)}`}>
            <Button className="w-full" size="lg">
              Відкрити тестову пошту
            </Button>
          </Link>
          <Link to={`/login${params.get('next') ? `?next=${encodeURIComponent(params.get('next')!)}` : ''}`}>
            <Button className="w-full" variant="ghost">
              Повернутися до входу
            </Button>
          </Link>
        </div>
      </div>
    )
  }

  return (
    <div className="animate-pop-in">
      <h2 className="text-[28px] font-extrabold">Створіть акаунт</h2>
      <p className="mt-1.5 text-sm text-muted">Безкоштовно. Займе менше хвилини.</p>
      <form className="mt-8 space-y-4" onSubmit={submit} noValidate>
        <Field label="Ім’я" error={errors.displayName} htmlFor="name">
          <Input
            id="name"
            value={form.displayName}
            onChange={(e) => setForm({ ...form, displayName: e.target.value })}
            placeholder="Як до вас звертатися"
            autoComplete="name"
            autoFocus
          />
        </Field>
        <Field label="Електронна пошта" error={errors.email} htmlFor="reg-email">
          <Input
            id="reg-email"
            type="email"
            value={form.email}
            onChange={(e) => setForm({ ...form, email: e.target.value })}
            invalid={!!errors.email}
            placeholder="you@example.com"
            autoComplete="email"
          />
        </Field>
        <Field label="Пароль" error={errors.password} hint="Щонайменше 8 символів, літери та цифри" htmlFor="reg-password">
          <Input
            id="reg-password"
            type="password"
            value={form.password}
            onChange={(e) => setForm({ ...form, password: e.target.value })}
            invalid={!!errors.password}
            autoComplete="new-password"
          />
          {form.password && (
            <div className="flex gap-1 pt-1">
              {[0, 1, 2, 3].map((i) => (
                <div
                  key={i}
                  className={clsx(
                    'h-1 flex-1 rounded-full',
                    i < s ? (s <= 1 ? 'bg-danger' : s === 2 ? 'bg-warning' : 'bg-success') : 'bg-surface-3',
                  )}
                />
              ))}
            </div>
          )}
        </Field>
        <Field label="Основна валюта" hint="У ній рахуються бюджети та аналітика" htmlFor="reg-currency">
          <Select
            id="reg-currency"
            value={form.preferredCurrency}
            onChange={(e) => setForm({ ...form, preferredCurrency: e.target.value })}
          >
            {CURRENCIES.map((c) => (
              <option key={c}>{c}</option>
            ))}
          </Select>
        </Field>
        <Button type="submit" size="lg" className="w-full" loading={loading} icon={<UserPlus className="size-4" />}>
          Зареєструватися
        </Button>
        <ul className="space-y-1.5 pt-2 text-xs text-muted">
          <li className="flex items-center gap-2">
            <CheckCircle2 className="size-3.5 text-success" /> Паролі зберігаються з Argon2id
          </li>
          <li className="flex items-center gap-2">
            <CheckCircle2 className="size-3.5 text-success" /> Дані для навчання AI — лише за вашою згодою
          </li>
        </ul>
      </form>
      <p className="mt-6 text-center text-sm text-muted">
        Вже маєте акаунт?{' '}
        <Link to="/login" className="font-semibold text-primary hover:underline">
          Увійти
        </Link>
      </p>
    </div>
  )
}

import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { toast } from 'sonner'
import { CheckCircle2, KeyRound, Loader2, MailCheck, XCircle } from 'lucide-react'
import { ApiError, api, errorMessage } from '@/lib/api'
import { Button, Field, Input } from '@/components/ui'

function StatusCard({
  icon,
  tone,
  title,
  text,
  children,
}: {
  icon: React.ReactNode
  tone: 'primary' | 'danger'
  title: string
  text?: React.ReactNode
  children?: React.ReactNode
}) {
  return (
    <div className="animate-pop-in text-center">
      <div
        className={`mx-auto mb-5 grid size-16 place-items-center rounded-3xl ${tone === 'primary' ? 'bg-primary-soft text-primary' : 'bg-danger-soft text-danger'}`}
      >
        {icon}
      </div>
      <h2 className="text-2xl font-extrabold">{title}</h2>
      {text && <p className="mt-2 text-sm text-muted">{text}</p>}
      <div className="mt-6 grid gap-2">{children}</div>
    </div>
  )
}

export function VerifyEmail() {
  const [params] = useSearchParams()
  const token = params.get('token')
  const [state, setState] = useState<'loading' | 'ok' | 'error'>('loading')
  const [message, setMessage] = useState('')
  const started = useRef(false)

  useEffect(() => {
    if (started.current) return
    started.current = true
    if (!token) {
      setState('error')
      setMessage('Посилання неповне — у ньому немає токена.')
      return
    }
    api('/api/auth/verify-email', { method: 'POST', body: { token }, auth: false })
      .then(() => setState('ok'))
      .catch((e) => {
        setState('error')
        setMessage(errorMessage(e))
      })
  }, [token])

  if (state === 'loading')
    return <StatusCard icon={<Loader2 className="size-8 animate-spin" />} tone="primary" title="Підтверджуємо адресу…" />
  if (state === 'ok')
    return (
      <StatusCard icon={<CheckCircle2 className="size-8" />} tone="primary" title="Пошту підтверджено" text="Тепер можна увійти до SpendWise.">
        <Link to="/login">
          <Button size="lg" className="w-full">
            Увійти
          </Button>
        </Link>
      </StatusCard>
    )
  return (
    <StatusCard icon={<XCircle className="size-8" />} tone="danger" title="Не вдалося підтвердити" text={message}>
      <Link to="/login">
        <Button size="lg" variant="outline" className="w-full">
          До входу — там можна надіслати лист повторно
        </Button>
      </Link>
    </StatusCard>
  )
}

export function ForgotPassword() {
  const [email, setEmail] = useState('')
  const [loading, setLoading] = useState(false)
  const [sent, setSent] = useState(false)

  if (sent)
    return (
      <StatusCard
        icon={<MailCheck className="size-8" />}
        tone="primary"
        title="Перевірте пошту"
        text="Якщо акаунт з такою адресою існує, ми надіслали посилання для відновлення. Воно дійсне 30 хвилин."
      >
        <Link to={`/mailbox?email=${encodeURIComponent(email)}`}>
          <Button size="lg" className="w-full">
            Відкрити тестову пошту
          </Button>
        </Link>
        <Link to="/login">
          <Button variant="ghost" className="w-full">
            Повернутися до входу
          </Button>
        </Link>
      </StatusCard>
    )

  return (
    <div className="animate-pop-in">
      <h2 className="text-[28px] font-extrabold">Відновлення пароля</h2>
      <p className="mt-1.5 text-sm text-muted">Вкажіть пошту — надішлемо посилання для встановлення нового пароля.</p>
      <form
        className="mt-8 space-y-4"
        onSubmit={async (e) => {
          e.preventDefault()
          setLoading(true)
          try {
            await api('/api/auth/forgot-password', { method: 'POST', body: { email }, auth: false })
            setSent(true)
          } catch (err) {
            toast.error(errorMessage(err))
          } finally {
            setLoading(false)
          }
        }}
      >
        <Field label="Електронна пошта" htmlFor="fp-email">
          <Input id="fp-email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoFocus />
        </Field>
        <Button type="submit" size="lg" className="w-full" loading={loading}>
          Надіслати посилання
        </Button>
      </form>
      <p className="mt-6 text-center text-sm text-muted">
        Згадали пароль?{' '}
        <Link to="/login" className="font-semibold text-primary hover:underline">
          Увійти
        </Link>
      </p>
    </div>
  )
}

export function ResetPassword() {
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const token = params.get('token') || ''
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)

  return (
    <div className="animate-pop-in">
      <div className="mb-5 grid size-12 place-items-center rounded-2xl bg-primary-soft text-primary">
        <KeyRound className="size-6" />
      </div>
      <h2 className="text-[28px] font-extrabold">Новий пароль</h2>
      <p className="mt-1.5 text-sm text-muted">Після зміни пароля всі активні сесії буде завершено.</p>
      <form
        className="mt-8 space-y-4"
        onSubmit={async (e) => {
          e.preventDefault()
          if (password !== confirm) {
            setError('Паролі не збігаються')
            return
          }
          setLoading(true)
          setError(null)
          try {
            await api('/api/auth/reset-password', { method: 'POST', body: { token, newPassword: password }, auth: false })
            toast.success('Пароль змінено', { description: 'Увійдіть з новим паролем.' })
            navigate('/login')
          } catch (err) {
            setError(err instanceof ApiError ? err.fieldError('newPassword') || err.detail : errorMessage(err))
          } finally {
            setLoading(false)
          }
        }}
      >
        <Field label="Новий пароль" hint="Щонайменше 8 символів, літери та цифри" htmlFor="np">
          <Input id="np" type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="new-password" autoFocus />
        </Field>
        <Field label="Повторіть пароль" error={error || undefined} htmlFor="np2">
          <Input id="np2" type="password" value={confirm} onChange={(e) => setConfirm(e.target.value)} autoComplete="new-password" />
        </Field>
        <Button type="submit" size="lg" className="w-full" loading={loading} disabled={!token}>
          Зберегти пароль
        </Button>
        {!token && <p className="text-center text-sm text-danger">У посиланні немає токена відновлення.</p>}
      </form>
    </div>
  )
}

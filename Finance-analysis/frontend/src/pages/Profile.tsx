import { useState } from 'react'
import { useNavigate } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { AlertTriangle, BrainCircuit, KeyRound, LogOut, MonitorSmartphone, Save, ShieldCheck, Trash2, UserRound } from 'lucide-react'
import { api, ApiError, errorMessage } from '@/lib/api'
import { useAuth, useUser } from '@/lib/auth'
import { CURRENCIES, formatDate } from '@/lib/format'
import { qk, useInvalidateFinance } from '@/lib/queries'
import type { ProfileDto, User } from '@/lib/types'
import { Avatar, Badge, Button, Card, CardHeader, Field, Input, Modal, PageHeader, Select, Switch } from '@/components/ui'

export default function Profile() {
  const user = useUser()
  const { setUser, forget } = useAuth()
  const navigate = useNavigate()
  const invalidate = useInvalidateFinance()
  const qc = useQueryClient()
  const profile = useQuery({ queryKey: qk.me, queryFn: () => api<ProfileDto>('/api/me') })

  const [name, setName] = useState(user.displayName)
  const [currency, setCurrency] = useState(user.preferredCurrency)
  const [pw, setPw] = useState({ current: '', next: '', confirm: '' })
  const [pwError, setPwError] = useState<string>()
  const [deleteOpen, setDeleteOpen] = useState(false)

  const update = useMutation({
    mutationFn: (body: Partial<{ displayName: string; preferredCurrency: string; mlConsent: boolean }>) =>
      api<User>('/api/me', { method: 'PUT', body }),
    onSuccess: (u, vars) => {
      setUser(u)
      qc.invalidateQueries({ queryKey: qk.me })
      if (vars.preferredCurrency) invalidate()
      toast.success(vars.mlConsent === undefined ? 'Профіль збережено' : vars.mlConsent ? 'Дякуємо! Ваші виправлення допоможуть покращити AI' : 'Згоду відкликано, ваші дані для навчання видалено')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const changePw = useMutation({
    mutationFn: () => api('/api/me/password', { method: 'POST', body: { currentPassword: pw.current, newPassword: pw.next } }),
    onSuccess: () => {
      toast.success('Пароль змінено', { description: 'Увійдіть знову з новим паролем.' })
      forget()
      navigate('/login')
    },
    onError: (e) => setPwError(e instanceof ApiError ? e.fieldError('newPassword') || e.fieldError('currentPassword') || e.detail : errorMessage(e)),
  })

  const logoutAll = useMutation({
    mutationFn: () => api('/api/me/logout-all', { method: 'POST' }),
    onSuccess: () => {
      toast.success('Усі сесії завершено')
      forget()
      navigate('/login')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const dirty = name.trim() !== user.displayName || currency !== user.preferredCurrency
  const stats = profile.data?.stats

  return (
    <>
      <PageHeader title="Профіль" subtitle="Особисті дані, безпека та приватність" />
      <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
        <div className="space-y-6">
          <Card className="p-6">
            <div className="flex items-center gap-4">
              <Avatar name={user.displayName} size={64} />
              <div className="min-w-0">
                <div className="truncate text-xl font-bold">{user.displayName}</div>
                <div className="truncate text-sm text-muted">{user.email}</div>
                <div className="mt-1.5 flex flex-wrap gap-1.5">
                  {user.role === 'ADMIN' && <Badge tone="primary">адміністратор</Badge>}
                  {user.emailVerified && (
                    <Badge tone="success" icon={<ShieldCheck className="size-3" />}>
                      email підтверджено
                    </Badge>
                  )}
                  <Badge>з {formatDate(user.createdAt, true)}</Badge>
                </div>
              </div>
            </div>
            {stats && (
              <div className="mt-6 grid grid-cols-3 gap-3 text-center">
                {[
                  { v: stats.personalExpenses, l: 'витрат' },
                  { v: stats.groups, l: 'груп' },
                  { v: stats.customCategories, l: 'власних категорій' },
                ].map((s) => (
                  <div key={s.l} className="rounded-2xl bg-surface-2 py-3">
                    <div className="tabular font-display text-xl font-bold">{s.v}</div>
                    <div className="text-xs text-muted">{s.l}</div>
                  </div>
                ))}
              </div>
            )}
          </Card>

          <Card>
            <CardHeader title="Особисті дані" icon={<UserRound className="size-[18px]" />} />
            <form
              className="space-y-4 p-5"
              onSubmit={(e) => {
                e.preventDefault()
                update.mutate({ displayName: name.trim(), preferredCurrency: currency })
              }}
            >
              <Field label="Ім’я">
                <Input value={name} onChange={(e) => setName(e.target.value)} maxLength={100} />
              </Field>
              <Field label="Основна валюта" hint="Бюджети й аналітика за замовчуванням рахуються в ній">
                <Select value={currency} onChange={(e) => setCurrency(e.target.value)}>
                  {CURRENCIES.map((c) => (
                    <option key={c}>{c}</option>
                  ))}
                </Select>
              </Field>
              <Button type="submit" disabled={!dirty || !name.trim()} loading={update.isPending && update.variables?.mlConsent === undefined} icon={<Save className="size-4" />}>
                Зберегти
              </Button>
            </form>
          </Card>

          <Card>
            <CardHeader title="AI та приватність" icon={<BrainCircuit className="size-[18px]" />} />
            <div className="p-5">
              <Switch
                checked={user.mlConsent}
                disabled={update.isPending && update.variables?.mlConsent !== undefined}
                onChange={(v) => update.mutate({ mlConsent: v })}
                label="Допомагати покращувати класифікатор"
                description="Коли ви виправляєте категорію, запропоновану AI, опис витрати (без суми й дати) може використовуватися для перенавчання моделі. Відкликання згоди одразу видаляє всі ваші зразки."
              />
            </div>
          </Card>
        </div>

        <div className="space-y-6">
          <Card>
            <CardHeader title="Зміна пароля" subtitle="Після зміни потрібно буде увійти знову" icon={<KeyRound className="size-[18px]" />} />
            <form
              className="space-y-4 p-5"
              onSubmit={(e) => {
                e.preventDefault()
                setPwError(undefined)
                if (pw.next !== pw.confirm) return setPwError('Нові паролі не збігаються')
                changePw.mutate()
              }}
            >
              <Field label="Поточний пароль">
                <Input type="password" value={pw.current} onChange={(e) => setPw({ ...pw, current: e.target.value })} autoComplete="current-password" />
              </Field>
              <Field label="Новий пароль" hint="Щонайменше 8 символів, літери та цифри">
                <Input type="password" value={pw.next} onChange={(e) => setPw({ ...pw, next: e.target.value })} autoComplete="new-password" />
              </Field>
              <Field label="Повторіть новий пароль" error={pwError}>
                <Input type="password" value={pw.confirm} onChange={(e) => setPw({ ...pw, confirm: e.target.value })} autoComplete="new-password" />
              </Field>
              <Button type="submit" variant="secondary" disabled={!pw.current || !pw.next} loading={changePw.isPending}>
                Змінити пароль
              </Button>
            </form>
          </Card>

          <Card>
            <CardHeader title="Сесії" icon={<MonitorSmartphone className="size-[18px]" />} />
            <div className="flex flex-col gap-3 p-5 sm:flex-row sm:items-center sm:justify-between">
              <p className="text-[13px] text-muted">Завершити сеанси на всіх пристроях, включно з цим.</p>
              <Button variant="outline" icon={<LogOut className="size-4" />} loading={logoutAll.isPending} onClick={() => logoutAll.mutate()}>
                Вийти всюди
              </Button>
            </div>
          </Card>

          <Card className="border-danger/30">
            <CardHeader title="Видалення акаунта" icon={<AlertTriangle className="size-[18px]" />} />
            <div className="flex flex-col gap-3 p-5 sm:flex-row sm:items-center sm:justify-between">
              <p className="text-[13px] text-muted">
                Особисті витрати, бюджети й категорії буде видалено. У групах ваше ім’я залишиться в історії. Потрібен нульовий баланс у всіх групах.
              </p>
              <Button variant="danger" icon={<Trash2 className="size-4" />} onClick={() => setDeleteOpen(true)} className="shrink-0">
                Видалити
              </Button>
            </div>
          </Card>
        </div>
      </div>
      <DeleteAccountModal open={deleteOpen} onClose={() => setDeleteOpen(false)} />
    </>
  )
}

function DeleteAccountModal({ open, onClose }: { open: boolean; onClose: () => void }) {
  const { forget } = useAuth()
  const navigate = useNavigate()
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string>()
  const del = useMutation({
    mutationFn: () => api('/api/me', { method: 'DELETE', body: { password } }),
    onSuccess: () => {
      forget()
      toast.success('Акаунт видалено. Дякуємо, що були з нами!')
      navigate('/login')
    },
    onError: (e) => setError(errorMessage(e)),
  })
  return (
    <Modal
      open={open}
      onClose={onClose}
      size="sm"
      title="Видалити акаунт назавжди?"
      description="Цю дію не можна скасувати."
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button variant="danger" loading={del.isPending} disabled={!password} onClick={() => del.mutate()}>
            Видалити акаунт
          </Button>
        </>
      }
    >
      <Field label="Підтвердьте паролем" error={error}>
        <Input type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" autoFocus />
      </Field>
    </Modal>
  )
}

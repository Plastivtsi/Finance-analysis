import { useMemo, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { toast } from 'sonner'
import { AlertTriangle, ChevronLeft, ChevronRight, Pencil, PiggyBank, Plus, Target, Trash2 } from 'lucide-react'
import clsx from 'clsx'
import { api, errorMessage } from '@/lib/api'
import { formatMonth, money, percent, plural } from '@/lib/format'
import { qk, useCategories, useInvalidateFinance } from '@/lib/queries'
import type { BudgetStatus, CategoryBudgetStatus } from '@/lib/types'
import { Badge, Button, Card, CardHeader, EmptyState, Field, Input, Modal, PageHeader, Progress, Select, Skeleton } from '@/components/ui'
import { CategoryIcon } from '@/components/CategoryIcon'

function shiftMonth(ym: string, delta: number) {
  const [y, m] = ym.split('-').map(Number)
  const d = new Date(y, m - 1 + delta, 1)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`
}

function Ring({ value, size = 168 }: { value: number; size?: number }) {
  const r = (size - 18) / 2
  const c = 2 * Math.PI * r
  const v = Math.min(100, Math.max(0, value))
  const color = value >= 100 ? 'var(--danger)' : value >= 80 ? 'var(--warning)' : 'var(--primary)'
  return (
    <svg width={size} height={size} className="-rotate-90" aria-hidden>
      <circle cx={size / 2} cy={size / 2} r={r} stroke="var(--surface-3)" strokeWidth={14} fill="none" />
      <circle
        cx={size / 2}
        cy={size / 2}
        r={r}
        stroke={color}
        strokeWidth={14}
        fill="none"
        strokeLinecap="round"
        strokeDasharray={c}
        strokeDashoffset={c - (v / 100) * c}
        style={{ transition: 'stroke-dashoffset .6s ease' }}
      />
    </svg>
  )
}

export default function Budgets() {
  const current = new Date()
  const thisMonth = `${current.getFullYear()}-${String(current.getMonth() + 1).padStart(2, '0')}`
  const [month, setMonth] = useState(thisMonth)
  const [editTotal, setEditTotal] = useState(false)
  const [catModal, setCatModal] = useState<{ categoryId?: string; amount?: number } | null>(null)
  const invalidate = useInvalidateFinance()

  const q = useQuery({
    queryKey: [...qk.budgets, month],
    queryFn: () => api<BudgetStatus>('/api/budgets', { query: { month } }),
    placeholderData: (p) => p,
  })
  const b = q.data

  const removeCat = useMutation({
    mutationFn: (id: string) => api(`/api/budgets/categories/${id}`, { method: 'DELETE' }),
    onSuccess: () => {
      invalidate()
      toast.success('Бюджет категорії прибрано')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return (
    <>
      <PageHeader
        title="Бюджети"
        subtitle="Місячні ліміти та попередження про перевищення"
        actions={
          <div className="flex items-center gap-1 rounded-xl border border-border bg-surface p-1">
            <Button variant="ghost" size="icon-sm" onClick={() => setMonth((m) => shiftMonth(m, -1))} aria-label="Попередній місяць">
              <ChevronLeft className="size-4" />
            </Button>
            <span className="min-w-[140px] text-center text-sm font-semibold">{formatMonth(month)}</span>
            <Button
              variant="ghost"
              size="icon-sm"
              onClick={() => setMonth((m) => shiftMonth(m, 1))}
              disabled={month >= thisMonth}
              aria-label="Наступний місяць"
            >
              <ChevronRight className="size-4" />
            </Button>
          </div>
        }
      />

      {!b ? (
        <div className="grid gap-6 lg:grid-cols-[360px_1fr]">
          <Skeleton className="h-[380px] rounded-2xl" />
          <Skeleton className="h-[380px] rounded-2xl" />
        </div>
      ) : (
        <div className="grid gap-6 lg:grid-cols-[360px_minmax(0,1fr)]">
          <Card className="p-6">
            <div className="flex items-center justify-between">
              <h3 className="font-semibold">Загальний бюджет</h3>
              <Button variant="ghost" size="sm" icon={<Pencil className="size-3.5" />} onClick={() => setEditTotal(true)}>
                {b.monthlyBudget ? 'Змінити' : 'Встановити'}
              </Button>
            </div>
            {b.monthlyBudget ? (
              <>
                <div className="relative mx-auto mt-4 grid w-fit place-items-center">
                  <Ring value={b.percent} />
                  <div className="absolute text-center">
                    <div className="tabular font-display text-3xl font-extrabold">{percent(b.percent)}</div>
                    <div className="text-xs text-muted">використано</div>
                  </div>
                </div>
                <dl className="mt-6 space-y-3 text-sm">
                  <div className="flex justify-between">
                    <dt className="text-muted">Ліміт</dt>
                    <dd className="tabular font-semibold">{money(b.monthlyBudget, b.currency)}</dd>
                  </div>
                  <div className="flex justify-between">
                    <dt className="text-muted">Витрачено</dt>
                    <dd className="tabular font-semibold">{money(b.spent, b.currency)}</dd>
                  </div>
                  <div className="flex justify-between">
                    <dt className="text-muted">{(b.remaining ?? 0) >= 0 ? 'Залишок' : 'Перевищення'}</dt>
                    <dd className={clsx('tabular font-semibold', (b.remaining ?? 0) < 0 ? 'text-danger' : 'text-success')}>
                      {money(Math.abs(b.remaining ?? 0), b.currency)}
                    </dd>
                  </div>
                  {month === thisMonth && b.dailyAllowance !== null && (
                    <div className="rounded-xl bg-surface-2 p-3 text-[13px]">
                      Можна витрачати <b className="tabular">{money(b.dailyAllowance, b.currency)}</b> на день ще{' '}
                      {b.daysLeft} {plural(b.daysLeft, 'день', 'дні', 'днів')}
                    </div>
                  )}
                </dl>
              </>
            ) : (
              <EmptyState
                className="py-10"
                icon={<PiggyBank className="size-6" />}
                title="Бюджет не встановлено"
                text={`Витрачено цього місяця: ${money(b.spent, b.currency)}. Встановіть ліміт — і ми попередимо при наближенні до нього.`}
                action={<Button onClick={() => setEditTotal(true)}>Встановити бюджет</Button>}
              />
            )}
          </Card>

          <Card>
            <CardHeader
              title="Бюджети за категоріями"
              subtitle="Попередження при 80% і при перевищенні"
              icon={<Target className="size-[18px]" />}
              action={
                <Button size="sm" icon={<Plus className="size-4" />} onClick={() => setCatModal({})}>
                  Додати
                </Button>
              }
            />
            <div className="p-5 pt-4">
              {b.categories.length === 0 ? (
                <EmptyState
                  className="py-10"
                  icon={<Target className="size-6" />}
                  title="Немає лімітів за категоріями"
                  text="Наприклад, обмежте «Кафе та ресторани» до 2 000 ₴ на місяць."
                />
              ) : (
                <ul className="space-y-5">
                  {b.categories.map((c) => (
                    <CategoryBudgetRow
                      key={c.categoryId}
                      c={c}
                      currency={b.currency}
                      onEdit={() => setCatModal({ categoryId: c.categoryId, amount: c.budget })}
                      onDelete={() => removeCat.mutate(c.categoryId)}
                    />
                  ))}
                </ul>
              )}
            </div>
          </Card>
        </div>
      )}

      {b && b.warnings.length > 0 && (
        <Card className="mt-6 border-warning/40">
          <CardHeader title="Попередження" icon={<AlertTriangle className="size-[18px]" />} />
          <ul className="grid gap-2 p-5 pt-4 sm:grid-cols-2">
            {b.warnings.map((w, i) => (
              <li key={i} className={clsx('rounded-xl px-4 py-3 text-sm', w.level === 'EXCEEDED' ? 'bg-danger-soft text-danger' : 'bg-warning-soft text-warning')}>
                <div className="font-semibold">{w.message}</div>
                <div className="mt-0.5 text-xs opacity-80">
                  {money(w.spent, b.currency)} з {money(w.budget, b.currency)} · {percent(w.percent)}
                </div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      <TotalBudgetModal open={editTotal} onClose={() => setEditTotal(false)} current={b?.monthlyBudget ?? null} currency={b?.currency || 'UAH'} />
      <CategoryBudgetModal
        open={!!catModal}
        onClose={() => setCatModal(null)}
        initial={catModal}
        existing={b?.categories.map((c) => c.categoryId) || []}
        currency={b?.currency || 'UAH'}
      />
    </>
  )
}

function CategoryBudgetRow({ c, currency, onEdit, onDelete }: { c: CategoryBudgetStatus; currency: string; onEdit: () => void; onDelete: () => void }) {
  return (
    <li className="group">
      <div className="flex items-center gap-3">
        <CategoryIcon icon={c.icon} color={c.color} size={36} />
        <div className="min-w-0 flex-1">
          <div className="flex items-center justify-between gap-2">
            <span className="truncate text-sm font-semibold">{c.name}</span>
            <span className="tabular shrink-0 text-sm">
              <b>{money(c.spent, currency)}</b> <span className="text-muted">/ {money(c.budget, currency)}</span>
            </span>
          </div>
          <div className="mt-2 flex items-center gap-3">
            <Progress value={c.percent} size="sm" />
            {c.level !== 'OK' ? (
              <Badge tone={c.level === 'EXCEEDED' ? 'danger' : 'warning'}>{percent(c.percent)}</Badge>
            ) : (
              <span className="tabular w-10 text-right text-xs text-muted">{percent(c.percent)}</span>
            )}
          </div>
        </div>
        <div className="flex gap-0.5 md:opacity-0 md:group-hover:opacity-100">
          <Button variant="ghost" size="icon-sm" onClick={onEdit} aria-label="Змінити">
            <Pencil className="size-4" />
          </Button>
          <Button variant="ghost" size="icon-sm" onClick={onDelete} aria-label="Прибрати" className="hover:text-danger">
            <Trash2 className="size-4" />
          </Button>
        </div>
      </div>
    </li>
  )
}

function TotalBudgetModal({ open, onClose, current, currency }: { open: boolean; onClose: () => void; current: number | null; currency: string }) {
  const [value, setValue] = useState('')
  const [wasOpen, setWasOpen] = useState(false)
  if (open !== wasOpen) {
    setWasOpen(open)
    if (open) setValue(current ? String(current) : '')
  }
  const invalidate = useInvalidateFinance()
  const save = useMutation({
    mutationFn: (amount: string | null) => api('/api/budgets/total', { method: 'PUT', body: { amount } }),
    onSuccess: () => {
      invalidate()
      onClose()
      toast.success('Бюджет збережено')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Modal
      open={open}
      onClose={onClose}
      size="sm"
      title="Місячний бюджет"
      description={`Загальний ліміт витрат у ${currency} (особисті витрати + ваші частки в групах).`}
      footer={
        <>
          {current && (
            <Button variant="ghost" className="sm:mr-auto" onClick={() => save.mutate(null)}>
              Вимкнути
            </Button>
          )}
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button loading={save.isPending} onClick={() => save.mutate(value.replace(',', '.'))} disabled={!(Number(value.replace(',', '.')) > 0)}>
            Зберегти
          </Button>
        </>
      }
    >
      <Field label="Сума на місяць">
        <Input
          value={value}
          onChange={(e) => setValue(e.target.value)}
          inputMode="decimal"
          className="tabular h-12 text-xl font-semibold"
          placeholder="20000"
          autoFocus
        />
      </Field>
    </Modal>
  )
}

function CategoryBudgetModal({
  open,
  onClose,
  initial,
  existing,
  currency,
}: {
  open: boolean
  onClose: () => void
  initial: { categoryId?: string; amount?: number } | null
  existing: string[]
  currency: string
}) {
  const categories = useCategories()
  const invalidate = useInvalidateFinance()
  const [categoryId, setCategoryId] = useState('')
  const [amount, setAmount] = useState('')
  const options = useMemo(
    () => (categories.data || []).filter((c) => c.id === initial?.categoryId || !existing.includes(c.id)),
    [categories.data, existing, initial],
  )
  const [lastKey, setLastKey] = useState<string>('')
  const key = open ? `${initial?.categoryId || 'new'}` : ''
  if (key !== lastKey) {
    setLastKey(key)
    setCategoryId(initial?.categoryId || '')
    setAmount(initial?.amount ? String(initial.amount) : '')
  }
  const save = useMutation({
    mutationFn: () => api(`/api/budgets/categories/${categoryId}`, { method: 'PUT', body: { amount: amount.replace(',', '.') } }),
    onSuccess: () => {
      invalidate()
      onClose()
      toast.success('Ліміт категорії збережено')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Modal
      open={open}
      onClose={onClose}
      size="sm"
      title={initial?.categoryId ? 'Змінити ліміт' : 'Ліміт для категорії'}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button loading={save.isPending} disabled={!categoryId || !(Number(amount.replace(',', '.')) > 0)} onClick={() => save.mutate()}>
            Зберегти
          </Button>
        </>
      }
    >
      <div className="space-y-4">
        <Field label="Категорія">
          <Select value={categoryId} onChange={(e) => setCategoryId(e.target.value)} disabled={!!initial?.categoryId}>
            <option value="">Оберіть категорію</option>
            {options.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
              </option>
            ))}
          </Select>
        </Field>
        <Field label={`Ліміт на місяць, ${currency}`}>
          <Input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" className="tabular" placeholder="3000" />
        </Field>
      </div>
    </Modal>
  )
}

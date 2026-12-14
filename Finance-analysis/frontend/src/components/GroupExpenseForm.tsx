import { useMemo, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Check, Divide, Hash, Percent, Wallet } from 'lucide-react'
import clsx from 'clsx'
import { api, ApiError, errorMessage } from '@/lib/api'
import { money, SPLIT_LABEL, todayISO } from '@/lib/format'
import { useCategories, useInvalidateFinance } from '@/lib/queries'
import { useUser } from '@/lib/auth'
import type { GroupExpense, Member, SplitType } from '@/lib/types'
import { Avatar, Button, Field, Input, Modal, Select } from './ui'
import { CategoryPicker, SuggestionBar, useSuggestion } from './ExpenseForm'

interface Row {
  userId: string
  on: boolean
  amount: string
  percent: string
  weight: string
}

const num = (s: string) => {
  const v = Number(String(s).replace(',', '.').replace(/\s/g, ''))
  return Number.isFinite(v) ? v : NaN
}

/** Клієнтський попередній розрахунок часток — та ж логіка, що й SplitCalculator на сервері. */
export function previewSplit(total: number, type: SplitType, rows: Row[]): { shares: Record<string, number>; error: string | null } {
  const active = rows.filter((r) => r.on)
  const shares: Record<string, number> = {}
  if (!active.length) return { shares, error: 'Оберіть хоча б одного учасника' }
  if (!(total > 0)) return { shares, error: null }
  const cents = Math.round(total * 100)
  const largestRemainder = (exact: number[]) => {
    const alloc = exact.map((x) => Math.floor(x + 1e-9))
    let rem = cents - alloc.reduce((a, b) => a + b, 0)
    const order = exact.map((x, i) => ({ i, f: x - Math.floor(x + 1e-9) })).sort((a, b) => b.f - a.f || a.i - b.i)
    for (let k = 0; rem > 0 && k < order.length; k++, rem--) alloc[order[k].i]++
    return alloc
  }
  if (type === 'EQUAL') {
    const base = Math.floor(cents / active.length)
    const rem = cents % active.length
    active.forEach((r, i) => (shares[r.userId] = (base + (i < rem ? 1 : 0)) / 100))
    return { shares, error: null }
  }
  if (type === 'EXACT') {
    let sum = 0
    for (const r of active) {
      const v = num(r.amount || '0')
      if (!(v >= 0)) return { shares, error: 'Вкажіть суму кожного учасника' }
      shares[r.userId] = v
      sum += Math.round(v * 100)
    }
    if (sum !== cents) {
      const diff = (cents - sum) / 100
      return { shares, error: diff > 0 ? `Не розподілено ${money(diff)}` : `Перевищено на ${money(-diff)}` }
    }
    return { shares, error: null }
  }
  if (type === 'PERCENT') {
    const ps = active.map((r) => num(r.percent))
    if (ps.some((p) => !(p > 0 && p <= 100))) return { shares, error: 'Відсоток кожного — від 0 до 100' }
    const sum = ps.reduce((a, b) => a + b, 0)
    if (Math.abs(sum - 100) > 1e-6) return { shares, error: `Сума відсотків ${+sum.toFixed(4)}% — має бути 100%` }
    const alloc = largestRemainder(ps.map((p) => (cents * p) / 100))
    active.forEach((r, i) => (shares[r.userId] = alloc[i] / 100))
    return { shares, error: null }
  }
  const ws = active.map((r) => num(r.weight))
  if (ws.some((w) => !(Number.isInteger(w) && w >= 1 && w <= 1000))) return { shares, error: 'Частки — цілі числа від 1 до 1000' }
  const tw = ws.reduce((a, b) => a + b, 0)
  const alloc = largestRemainder(ws.map((w) => (cents * w) / tw))
  active.forEach((r, i) => (shares[r.userId] = alloc[i] / 100))
  return { shares, error: null }
}

const SPLIT_ICONS: Record<SplitType, React.ReactNode> = {
  EQUAL: <Divide className="size-3.5" />,
  EXACT: <Wallet className="size-3.5" />,
  PERCENT: <Percent className="size-3.5" />,
  SHARES: <Hash className="size-3.5" />,
}

function initialRows(members: Member[], expense: GroupExpense | null | undefined): Row[] {
  const active = members.filter((m) => m.status === 'ACTIVE' || expense?.shares.some((s) => s.userId === m.userId))
  return active.map((m) => {
    const s = expense?.shares.find((x) => x.userId === m.userId)
    return {
      userId: m.userId,
      on: expense ? !!s : m.status === 'ACTIVE',
      amount: s ? String(s.amount) : '',
      percent: s?.percent != null ? String(+Number(s.percent).toFixed(4)) : '',
      weight: s?.weight != null ? String(s.weight) : '1',
    }
  })
}

export function GroupExpenseModal({
  open,
  onClose,
  groupId,
  currency,
  members,
  expense,
}: {
  open: boolean
  onClose: () => void
  groupId: string
  currency: string
  members: Member[]
  expense?: GroupExpense | null
}) {
  const me = useUser()
  const invalidate = useInvalidateFinance()
  const [description, setDescription] = useState('')
  const [amount, setAmount] = useState('')
  const [date, setDate] = useState(todayISO())
  const [categoryId, setCategoryId] = useState<string | null>(null)
  const [touchedCategory, setTouchedCategory] = useState(false)
  const [payerId, setPayerId] = useState(me.id)
  const [splitType, setSplitType] = useState<SplitType>('EQUAL')
  const [rows, setRows] = useState<Row[]>([])
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [openKey, setOpenKey] = useState('')

  const key = open ? expense?.id || 'new' : ''
  if (key !== openKey) {
    setOpenKey(key)
    if (open) {
      setDescription(expense?.description || '')
      setAmount(expense ? String(expense.amount) : '')
      setDate(expense?.date || todayISO())
      setCategoryId(expense?.categoryId || null)
      setTouchedCategory(!!expense)
      setPayerId(expense?.payerId || me.id)
      setSplitType(expense?.splitType || 'EQUAL')
      setRows(initialRows(members, expense))
      setErrors({})
    }
  }

  const categories = useCategories()
  // У групах — лише стандартні категорії: їх бачать усі учасники
  const groupCategories = useMemo(() => (categories.data || []).filter((c) => c.system), [categories.data])
  const suggestion = useSuggestion(description, open && !touchedCategory)
  if (suggestion.suggestion && !touchedCategory && !categoryId && suggestion.suggestion.confidence >= 0.55) {
    setCategoryId(suggestion.suggestion.categoryId)
  }

  const total = num(amount)
  const preview = useMemo(() => previewSplit(total, splitType, rows), [total, splitType, rows])
  const memberName = (id: string) => members.find((m) => m.userId === id)?.displayName || '—'
  const payers = members.filter((m) => m.status === 'ACTIVE' || m.userId === expense?.payerId)

  const setRow = (id: string, patch: Partial<Row>) => setRows((rs) => rs.map((r) => (r.userId === id ? { ...r, ...patch } : r)))

  const fillEvenly = () => {
    const act = rows.filter((r) => r.on)
    if (!act.length) return
    if (splitType === 'PERCENT') {
      const base = Math.floor((100 / act.length) * 100) / 100
      const last = +(100 - base * (act.length - 1)).toFixed(2)
      // Лічильник рахуємо поза updater-функцією: React може викликати її повторно (StrictMode)
      const lastId = act[act.length - 1].userId
      setRows(rows.map((r) => (r.on ? { ...r, percent: String(r.userId === lastId ? last : base) } : r)))
    } else if (splitType === 'EXACT' && total > 0) {
      const p = previewSplit(total, 'EQUAL', rows)
      setRows(rows.map((r) => (r.on ? { ...r, amount: String(p.shares[r.userId]) } : r)))
    }
  }

  const save = useMutation({
    mutationFn: () => {
      const participants = rows
        .filter((r) => r.on)
        .map((r) => ({
          userId: r.userId,
          amount: splitType === 'EXACT' ? String(r.amount || '0').replace(',', '.') : null,
          percent: splitType === 'PERCENT' ? String(r.percent).replace(',', '.') : null,
          weight: splitType === 'SHARES' ? Number(r.weight) : null,
        }))
      const body = {
        description: description.trim(),
        amount: amount.replace(',', '.').replace(/\s/g, ''),
        date,
        categoryId,
        payerId,
        splitType,
        participants,
        expectedVersion: expense?.version,
      }
      return expense
        ? api<GroupExpense>(`/api/groups/${groupId}/expenses/${expense.id}`, { method: 'PUT', body })
        : api<GroupExpense>(`/api/groups/${groupId}/expenses`, { method: 'POST', body })
    },
    onSuccess: () => {
      invalidate()
      onClose()
      toast.success(expense ? 'Витрату оновлено' : 'Витрату додано', { description: 'Баланси учасників перераховано.' })
    },
    onError: (e) => {
      if (e instanceof ApiError) {
        if (e.code === 'VERSION_CONFLICT') {
          invalidate()
          toast.error('Витрату щойно змінив інший учасник', { description: 'Дані оновлено — відкрийте витрату ще раз.' })
          onClose()
          return
        }
        const fe: Record<string, string> = {}
        for (const [k, v] of Object.entries(e.errors)) fe[k.split('[')[0]] = v[0]
        if (!Object.keys(fe).length) fe._ = e.detail
        setErrors(fe)
      } else toast.error(errorMessage(e))
    },
  })

  const canSave = description.trim() && total > 0 && !preview.error && !!payerId

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title={expense ? 'Редагування спільної витрати' : 'Нова спільна витрата'}
      description={`Валюта групи — ${currency}`}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button loading={save.isPending} disabled={!canSave} onClick={() => save.mutate()} icon={<Check className="size-4" />}>
            {expense ? 'Зберегти' : 'Додати'}
          </Button>
        </>
      }
    >
      <div className="space-y-4">
        <div className="grid gap-4 sm:grid-cols-[1fr_170px]">
          <Field label="Опис" error={errors.description}>
            <Input value={description} onChange={(e) => setDescription(e.target.value)} placeholder="Напр.: Оренда будинку" maxLength={500} autoFocus />
          </Field>
          <Field label={`Сума, ${currency}`} error={errors.amount}>
            <Input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" placeholder="0.00" className="tabular text-right font-semibold" />
          </Field>
        </div>
        {!touchedCategory && (
          <SuggestionBar
            suggestion={suggestion.suggestion}
            loading={suggestion.loading}
            selectedId={categoryId}
            onPick={(id) => {
              setCategoryId(id)
              setTouchedCategory(true)
            }}
          />
        )}
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Дата" error={errors.date}>
            <Input type="date" value={date} onChange={(e) => setDate(e.target.value)} max={todayISO()} />
          </Field>
          <Field label="Хто платив" error={errors.payerId}>
            <Select value={payerId} onChange={(e) => setPayerId(e.target.value)}>
              {payers.map((m) => (
                <option key={m.userId} value={m.userId}>
                  {m.displayName}
                  {m.userId === me.id ? ' (ви)' : ''}
                </option>
              ))}
            </Select>
          </Field>
        </div>
        <Field label="Категорія">
          <CategoryPicker
            categories={groupCategories}
            value={categoryId}
            onChange={(id) => {
              setCategoryId(id)
              setTouchedCategory(true)
            }}
          />
        </Field>

        <div className="rounded-2xl border border-border">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border px-4 py-3">
            <span className="text-sm font-semibold">Розподіл</span>
            <div className="flex flex-wrap gap-1 rounded-xl bg-surface-2 p-1">
              {(['EQUAL', 'EXACT', 'PERCENT', 'SHARES'] as SplitType[]).map((t) => (
                <button
                  key={t}
                  type="button"
                  onClick={() => setSplitType(t)}
                  className={clsx(
                    'inline-flex h-7 items-center gap-1.5 rounded-lg px-2.5 text-xs font-medium transition-all cursor-pointer',
                    splitType === t ? 'bg-surface text-text shadow-sm' : 'text-muted hover:text-text',
                  )}
                >
                  {SPLIT_ICONS[t]} {SPLIT_LABEL[t]}
                </button>
              ))}
            </div>
          </div>
          <ul className="divide-y divide-border">
            {rows.map((r) => (
              <li key={r.userId} className={clsx('flex items-center gap-3 px-4 py-2.5', !r.on && 'opacity-55')}>
                <input
                  type="checkbox"
                  checked={r.on}
                  onChange={(e) => setRow(r.userId, { on: e.target.checked })}
                  className="size-4 cursor-pointer accent-[var(--primary)]"
                  aria-label={`Учасник ${memberName(r.userId)}`}
                />
                <Avatar name={memberName(r.userId)} size={28} />
                <span className="min-w-0 flex-1 truncate text-sm">
                  {memberName(r.userId)}
                  {r.userId === me.id && <span className="text-muted"> (ви)</span>}
                </span>
                {r.on && splitType === 'EXACT' && (
                  <Input
                    value={r.amount}
                    onChange={(e) => setRow(r.userId, { amount: e.target.value })}
                    inputMode="decimal"
                    placeholder="0.00"
                    className="tabular h-8 w-24 text-right text-sm"
                    aria-label="Сума"
                  />
                )}
                {r.on && splitType === 'PERCENT' && (
                  <div className="relative">
                    <Input
                      value={r.percent}
                      onChange={(e) => setRow(r.userId, { percent: e.target.value })}
                      inputMode="decimal"
                      className="tabular h-8 w-20 pr-6 text-right text-sm"
                      aria-label="Відсоток"
                    />
                    <span className="pointer-events-none absolute right-2 top-1/2 -translate-y-1/2 text-xs text-muted">%</span>
                  </div>
                )}
                {r.on && splitType === 'SHARES' && (
                  <div className="flex items-center gap-1">
                    <Button variant="outline" size="icon-sm" onClick={() => setRow(r.userId, { weight: String(Math.max(1, (num(r.weight) || 1) - 1)) })} aria-label="Менше">
                      −
                    </Button>
                    <Input value={r.weight} onChange={(e) => setRow(r.userId, { weight: e.target.value })} inputMode="numeric" className="tabular h-8 w-12 text-center text-sm" aria-label="Частки" />
                    <Button variant="outline" size="icon-sm" onClick={() => setRow(r.userId, { weight: String((num(r.weight) || 0) + 1) })} aria-label="Більше">
                      +
                    </Button>
                  </div>
                )}
                <span className="tabular w-24 text-right text-sm font-semibold">
                  {r.on && preview.shares[r.userId] !== undefined && total > 0 ? money(preview.shares[r.userId], currency) : '—'}
                </span>
              </li>
            ))}
          </ul>
          <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border bg-surface-2/60 px-4 py-2.5 text-[13px]">
            {preview.error ? <span className="font-medium text-danger">{preview.error}</span> : <span className="text-success">✓ Розподіл коректний</span>}
            {(splitType === 'PERCENT' || splitType === 'EXACT') && (
              <button type="button" onClick={fillEvenly} className="font-semibold text-primary hover:underline cursor-pointer">
                Заповнити порівну
              </button>
            )}
          </div>
        </div>
        {(errors.participants || errors._) && (
          <p className="rounded-xl bg-danger-soft px-3 py-2 text-sm text-danger" role="alert">
            {errors.participants || errors._}
          </p>
        )}
      </div>
    </Modal>
  )
}

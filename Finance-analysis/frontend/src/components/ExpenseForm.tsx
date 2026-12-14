import { useEffect, useMemo, useRef, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Sparkles, Wand2 } from 'lucide-react'
import clsx from 'clsx'
import { api, ApiError, errorMessage, newIdempotencyKey } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { CURRENCIES, money, percent, todayISO } from '@/lib/format'
import { useCategories, useInvalidateFinance, waitForJob } from '@/lib/queries'
import type { Category, Expense, Suggestion } from '@/lib/types'
import { Button, Field, Input, Modal, Select } from './ui'
import { CategoryIcon } from './CategoryIcon'

/** Підказка категорії від ML з debounce (FR-06). */
export function useSuggestion(description: string, enabled = true) {
  const [suggestion, setSuggestion] = useState<Suggestion | null>(null)
  const [loading, setLoading] = useState(false)
  useEffect(() => {
    const text = description.trim()
    if (!enabled || text.length < 3) {
      setSuggestion(null)
      return
    }
    const ctrl = new AbortController()
    const t = setTimeout(async () => {
      setLoading(true)
      try {
        const r = await api<{ suggestion: Suggestion | null }>('/api/ml/predict', {
          method: 'POST',
          body: { description: text },
          signal: ctrl.signal,
        })
        setSuggestion(r.suggestion)
      } catch {
        setSuggestion(null)
      } finally {
        if (!ctrl.signal.aborted) setLoading(false)
      }
    }, 350)
    return () => {
      clearTimeout(t)
      ctrl.abort()
    }
  }, [description, enabled])
  return { suggestion, loading }
}

export function SuggestionBar({
  suggestion,
  loading,
  selectedId,
  onPick,
}: {
  suggestion: Suggestion | null
  loading: boolean
  selectedId: string | null
  onPick: (id: string) => void
}) {
  if (!suggestion && !loading) return null
  return (
    <div className="rounded-2xl border border-primary/25 bg-primary-soft/60 p-3">
      <div className="mb-2 flex items-center gap-2 text-[13px] font-medium text-primary-soft-fg">
        <Sparkles className={clsx('size-4', loading && 'animate-pulse')} />
        {loading && !suggestion
          ? 'AI аналізує опис…'
          : suggestion?.source === 'HISTORY'
            ? 'Як ви вже категоризували раніше'
            : 'AI пропонує категорію'}
      </div>
      {suggestion && (
        <div className="flex flex-wrap gap-2">
          {[
            { categoryId: suggestion.categoryId, name: suggestion.categoryName, color: suggestion.color, icon: suggestion.icon, probability: suggestion.confidence },
            ...suggestion.alternatives.filter((a) => a.categoryId !== suggestion.categoryId).slice(0, 2),
          ].map((a, i) => (
            <button
              key={a.categoryId}
              type="button"
              onClick={() => onPick(a.categoryId)}
              className={clsx(
                'inline-flex items-center gap-2 rounded-full border px-2.5 py-1 text-[13px] font-medium transition-all cursor-pointer',
                selectedId === a.categoryId
                  ? 'border-primary bg-surface text-text shadow-sm ring-2 ring-[var(--ring)]'
                  : 'border-border bg-surface/70 text-text-2 hover:bg-surface',
                i > 0 && 'opacity-80',
              )}
            >
              <span className="size-2 rounded-full" style={{ background: a.color }} />
              {a.name}
              <span className="tabular text-xs text-muted">{percent(a.probability * 100)}</span>
            </button>
          ))}
        </div>
      )}
    </div>
  )
}

export function CategoryPicker({
  categories,
  value,
  onChange,
  allowNone = true,
}: {
  categories: Category[]
  value: string | null
  onChange: (id: string | null) => void
  allowNone?: boolean
}) {
  return (
    <div className="scrollbar-thin grid max-h-52 grid-cols-2 gap-1.5 overflow-y-auto pr-1 sm:grid-cols-3">
      {allowNone && (
        <button
          type="button"
          onClick={() => onChange(null)}
          className={clsx(
            'flex items-center gap-2 rounded-xl border px-2.5 py-2 text-left text-[13px] transition-colors cursor-pointer',
            value === null ? 'border-primary bg-primary-soft text-primary-soft-fg' : 'border-border hover:bg-surface-2',
          )}
        >
          <Wand2 className="size-4 shrink-0" />
          <span className="truncate">Визначить AI</span>
        </button>
      )}
      {categories.map((c) => (
        <button
          key={c.id}
          type="button"
          onClick={() => onChange(c.id)}
          className={clsx(
            'flex items-center gap-2 rounded-xl border px-2 py-1.5 text-left text-[13px] transition-colors cursor-pointer',
            value === c.id ? 'border-primary bg-primary-soft font-medium text-text' : 'border-border hover:bg-surface-2',
          )}
        >
          <CategoryIcon icon={c.icon} color={c.color} size={24} className="rounded-lg" />
          <span className="truncate">{c.name}</span>
        </button>
      ))}
    </div>
  )
}

/** Створення / редагування особистої витрати (FR-04). */
export function ExpenseFormModal({
  open,
  onClose,
  expense,
}: {
  open: boolean
  onClose: () => void
  expense?: Expense | null
}) {
  const { user } = useAuth()
  const categories = useCategories()
  const invalidate = useInvalidateFinance()
  const editing = !!expense
  const [amount, setAmount] = useState('')
  const [currency, setCurrency] = useState(user?.preferredCurrency || 'UAH')
  const [description, setDescription] = useState('')
  const [date, setDate] = useState(todayISO())
  const [categoryId, setCategoryId] = useState<string | null>(null)
  const [touchedCategory, setTouchedCategory] = useState(false)
  const [errors, setErrors] = useState<Record<string, string>>({})
  const idemKey = useRef(newIdempotencyKey())

  useEffect(() => {
    if (!open) return
    idemKey.current = newIdempotencyKey()
    setErrors({})
    setTouchedCategory(!!expense)
    setAmount(expense ? String(expense.amount) : '')
    setCurrency(expense?.currency || user?.preferredCurrency || 'UAH')
    setDescription(expense?.description || '')
    setDate(expense?.date || todayISO())
    setCategoryId(expense?.categoryId ?? null)
  }, [open, expense, user?.preferredCurrency])

  const { suggestion, loading: suggesting } = useSuggestion(description, open && (!editing || description !== expense?.description))

  // Автоматично підставляємо впевнену підказку, поки користувач не обрав категорію сам.
  useEffect(() => {
    if (suggestion && !touchedCategory && suggestion.confidence >= 0.55) setCategoryId(suggestion.categoryId)
  }, [suggestion, touchedCategory])

  const pick = (id: string | null) => {
    setTouchedCategory(true)
    setCategoryId(id)
  }

  const mutation = useMutation({
    mutationFn: async () => {
      const body = {
        amount: amount.replace(',', '.').replace(/\s/g, ''),
        currency,
        description: description.trim(),
        date,
        categoryId,
      }
      if (editing) {
        return api<Expense>(`/api/expenses/${expense!.id}`, {
          method: 'PUT',
          body: { ...body, clearCategory: categoryId === null, expectedVersion: expense!.version },
        })
      }
      return api<Expense>('/api/expenses', { method: 'POST', body, headers: { 'Idempotency-Key': idemKey.current } })
    },
    onSuccess: (e) => {
      invalidate()
      onClose()
      toast.success(editing ? 'Витрату оновлено' : 'Витрату додано', {
        description: `${e.description} · ${money(e.amount, e.currency)}`,
      })
      e.budgetWarnings?.forEach((w) =>
        (w.level === 'EXCEEDED' ? toast.error : toast.warning)(w.message, {
          description: `${money(w.spent, user?.preferredCurrency)} з ${money(w.budget, user?.preferredCurrency)}`,
        }),
      )
      if (e.classificationJobId) {
        waitForJob(e.classificationJobId).then((job) => {
          invalidate()
          if (job?.applied && job.resultCategoryName) {
            toast(`AI визначив категорію: ${job.resultCategoryName}`, {
              description: `«${e.description}» · впевненість ${percent((job.resultConfidence ?? 0) * 100)}`,
              icon: <Sparkles className="size-4 text-primary" />,
            })
          }
        })
      }
    },
    onError: (err) => {
      if (err instanceof ApiError) {
        if (err.code === 'VERSION_CONFLICT') {
          invalidate()
          toast.error('Витрату змінено в іншій вкладці', { description: 'Ми оновили дані — відкрийте редагування ще раз.' })
          onClose()
          return
        }
        const fe: Record<string, string> = {}
        for (const [k, v] of Object.entries(err.errors)) fe[k] = v[0]
        setErrors(fe)
        if (!Object.keys(fe).length) toast.error(err.detail)
      } else toast.error(errorMessage(err))
    },
  })

  const sorted = useMemo(
    () => [...(categories.data || [])].sort((a, b) => Number(b.usageCount) - Number(a.usageCount) || a.name.localeCompare(b.name, 'uk')),
    [categories.data],
  )

  const submit = (e: React.FormEvent) => {
    e.preventDefault()
    const fe: Record<string, string> = {}
    const n = Number(amount.replace(',', '.').replace(/\s/g, ''))
    if (!amount || Number.isNaN(n) || n <= 0) fe.amount = 'Вкажіть суму більшу за 0'
    if (!description.trim()) fe.description = 'Вкажіть опис'
    if (!date) fe.date = 'Вкажіть дату'
    setErrors(fe)
    if (Object.keys(fe).length) return
    mutation.mutate()
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={editing ? 'Редагування витрати' : 'Нова витрата'}
      description={editing ? undefined : 'Категорію можна не обирати — її визначить AI.'}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button type="submit" form="expense-form" loading={mutation.isPending}>
            {editing ? 'Зберегти' : 'Додати витрату'}
          </Button>
        </>
      }
    >
      <form id="expense-form" onSubmit={submit} className="space-y-4" noValidate>
        <div className="grid grid-cols-[1fr_110px] gap-3">
          <Field label="Сума" error={errors.amount} htmlFor="exp-amount">
            <Input
              id="exp-amount"
              inputMode="decimal"
              placeholder="0,00"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              invalid={!!errors.amount}
              className="tabular h-12 text-xl font-semibold"
              autoFocus
            />
          </Field>
          <Field label="Валюта" error={errors.currency}>
            <Select value={currency} onChange={(e) => setCurrency(e.target.value)} className="h-12">
              {CURRENCIES.map((c) => (
                <option key={c}>{c}</option>
              ))}
            </Select>
          </Field>
        </div>
        <Field label="Опис" error={errors.description} htmlFor="exp-desc">
          <Input
            id="exp-desc"
            placeholder="Напр.: Сільпо продукти, таксі додому"
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            invalid={!!errors.description}
            maxLength={500}
          />
        </Field>
        <SuggestionBar suggestion={suggestion} loading={suggesting} selectedId={categoryId} onPick={pick} />
        <Field label="Категорія" error={errors.categoryId}>
          <CategoryPicker categories={sorted} value={categoryId} onChange={pick} />
        </Field>
        <Field label="Дата" error={errors.date} htmlFor="exp-date">
          <Input id="exp-date" type="date" value={date} max={todayISO()} onChange={(e) => setDate(e.target.value)} invalid={!!errors.date} />
        </Field>
      </form>
    </Modal>
  )
}

import { useEffect, useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { toast } from 'sonner'
import { ArrowLeft, MessageSquareText, Sparkles, Trash2 } from 'lucide-react'
import clsx from 'clsx'
import { api, ApiError, errorMessage, newIdempotencyKey } from '@/lib/api'
import { CURRENCIES, money, percent, todayISO } from '@/lib/format'
import { useCategories, useInvalidateFinance } from '@/lib/queries'
import type { Expense, NaturalDraft } from '@/lib/types'
import { Button, Input, Modal, Select, Textarea } from './ui'

const EXAMPLES = [
  'кава 65 грн, таксі додому 230',
  'вчора Сільпо 845,50 і аптека 312',
  'квитки на концерт $40; обід 280',
]

interface Row {
  include: boolean
  description: string
  amount: string
  currency: string
  date: string
  categoryId: string | null
  confidence: number | null
}

/** FR-05: введення витрат природною мовою з підтвердженням чернеток. */
export function QuickAddModal({ open, onClose, initialText = '' }: { open: boolean; onClose: () => void; initialText?: string }) {
  const [text, setText] = useState(initialText)
  const [rows, setRows] = useState<Row[] | null>(null)
  const categories = useCategories()
  const invalidate = useInvalidateFinance()

  const reset = () => {
    setRows(null)
    setText('')
  }
  const close = () => {
    reset()
    onClose()
  }

  const parse = useMutation({
    mutationFn: (t: string) =>
      api<{ items: NaturalDraft[]; mlAvailable: boolean }>('/api/expenses/natural-language', {
        method: 'POST',
        body: { text: t, today: todayISO() },
      }),
    onSuccess: (r) =>
      setRows(
        r.items.map((d) => ({
          include: d.amount !== null,
          description: d.description,
          amount: d.amount !== null ? String(d.amount) : '',
          currency: d.currency,
          date: d.date,
          categoryId: d.suggestion?.categoryId ?? null,
          confidence: d.suggestion?.confidence ?? null,
        })),
      ),
    onError: (e) => toast.error(errorMessage(e)),
  })

  const save = useMutation({
    mutationFn: (items: Row[]) =>
      api<Expense[]>('/api/expenses/batch', {
        method: 'POST',
        headers: { 'Idempotency-Key': newIdempotencyKey() },
        body: {
          items: items.map((r) => ({
            description: r.description.trim(),
            amount: r.amount.replace(',', '.'),
            currency: r.currency,
            date: r.date,
            categoryId: r.categoryId,
          })),
        },
      }),
    onSuccess: (list) => {
      invalidate()
      const total = list.reduce((s, e) => s + Number(e.amount), 0)
      toast.success(`Додано ${list.length} ${list.length === 1 ? 'витрату' : list.length < 5 ? 'витрати' : 'витрат'}`, {
        description: list.every((e) => e.currency === list[0].currency) ? `Разом ${money(total, list[0].currency)}` : undefined,
      })
      close()
    },
    onError: (e) => {
      if (e instanceof ApiError && e.code === 'VALIDATION_FAILED') toast.error('Перевірте суми та описи', { description: errorMessage(e) })
      else toast.error(errorMessage(e))
    },
  })

  useEffect(() => {
    if (!open) return
    setText(initialText)
    if (initialText.trim().length >= 3) parse.mutate(initialText)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open])

  const update = (i: number, patch: Partial<Row>) => setRows((rs) => rs!.map((r, j) => (j === i ? { ...r, ...patch } : r)))
  const selected = rows?.filter((r) => r.include) ?? []
  const valid = selected.length > 0 && selected.every((r) => r.description.trim() && Number(r.amount.replace(',', '.')) > 0)

  return (
    <Modal
      open={open}
      onClose={close}
      size="lg"
      title={
        <span className="flex items-center gap-2">
          <MessageSquareText className="size-5 text-primary" /> Швидке додавання
        </span>
      }
      description={rows ? 'Перевірте розпізнані витрати перед збереженням.' : 'Опишіть витрати своїми словами — ми розпізнаємо суми, дати та категорії.'}
      footer={
        rows ? (
          <>
            <Button variant="outline" icon={<ArrowLeft className="size-4" />} onClick={() => setRows(null)}>
              Назад
            </Button>
            <Button disabled={!valid} loading={save.isPending} onClick={() => save.mutate(selected)}>
              Зберегти {selected.length > 0 && `(${selected.length})`}
            </Button>
          </>
        ) : (
          <>
            <Button variant="outline" onClick={close}>
              Скасувати
            </Button>
            <Button
              icon={<Sparkles className="size-4" />}
              disabled={text.trim().length < 3}
              loading={parse.isPending}
              onClick={() => parse.mutate(text)}
            >
              Розпізнати
            </Button>
          </>
        )
      }
    >
      {!rows ? (
        <div className="space-y-3">
          <Textarea
            rows={4}
            value={text}
            onChange={(e) => setText(e.target.value)}
            placeholder="Напр.: вчора продукти в АТБ 450 грн, кава 65 і таксі 180"
            onKeyDown={(e) => {
              if (e.key === 'Enter' && (e.metaKey || e.ctrlKey) && text.trim().length >= 3) parse.mutate(text)
            }}
            autoFocus
          />
          <div className="flex flex-wrap gap-2">
            {EXAMPLES.map((ex) => (
              <button
                key={ex}
                type="button"
                onClick={() => setText(ex)}
                className="rounded-full border border-border bg-surface-2 px-3 py-1 text-xs text-text-2 transition-colors hover:border-primary hover:text-text cursor-pointer"
              >
                {ex}
              </button>
            ))}
          </div>
        </div>
      ) : (
        <div className="space-y-2.5">
          {rows.map((r, i) => (
            <div
              key={i}
              className={clsx(
                'rounded-2xl border p-3 transition-opacity',
                r.include ? 'border-border bg-surface' : 'border-dashed border-border opacity-55',
              )}
            >
              <div className="flex items-start gap-3">
                <input
                  type="checkbox"
                  checked={r.include}
                  onChange={(e) => update(i, { include: e.target.checked })}
                  className="mt-3 size-4 accent-[var(--primary)]"
                  aria-label="Включити"
                />
                <div className="grid min-w-0 flex-1 grid-cols-2 gap-2 sm:grid-cols-[1fr_110px_84px_138px]">
                  <Input
                    className="col-span-2 sm:col-span-1"
                    value={r.description}
                    onChange={(e) => update(i, { description: e.target.value })}
                    aria-label="Опис"
                  />
                  <Input
                    className="tabular"
                    inputMode="decimal"
                    value={r.amount}
                    placeholder="Сума"
                    invalid={r.include && !(Number(r.amount.replace(',', '.')) > 0)}
                    onChange={(e) => update(i, { amount: e.target.value })}
                    aria-label="Сума"
                  />
                  <Select value={r.currency} onChange={(e) => update(i, { currency: e.target.value })} aria-label="Валюта">
                    {CURRENCIES.map((c) => (
                      <option key={c}>{c}</option>
                    ))}
                  </Select>
                  <Input
                    className="col-span-2 sm:col-span-1"
                    type="date"
                    value={r.date}
                    max={todayISO()}
                    onChange={(e) => update(i, { date: e.target.value })}
                    aria-label="Дата"
                  />
                  <div className="col-span-2 flex items-center gap-2 sm:col-span-4">
                    <Select
                      value={r.categoryId ?? ''}
                      onChange={(e) => update(i, { categoryId: e.target.value || null, confidence: null })}
                      aria-label="Категорія"
                    >
                      <option value="">Визначить AI у фоні</option>
                      {categories.data?.map((c) => (
                        <option key={c.id} value={c.id}>
                          {c.name}
                        </option>
                      ))}
                    </Select>
                    {r.confidence !== null && (
                      <span className="inline-flex shrink-0 items-center gap-1 text-xs text-primary-soft-fg">
                        <Sparkles className="size-3.5" />
                        {percent(r.confidence * 100)}
                      </span>
                    )}
                    <Button
                      variant="ghost"
                      size="icon-sm"
                      onClick={() => setRows((rs) => rs!.filter((_, j) => j !== i))}
                      aria-label="Видалити рядок"
                    >
                      <Trash2 className="size-4" />
                    </Button>
                  </div>
                </div>
              </div>
            </div>
          ))}
          {rows.length === 0 && <p className="py-6 text-center text-sm text-muted">Немає витрат для збереження.</p>}
        </div>
      )}
    </Modal>
  )
}

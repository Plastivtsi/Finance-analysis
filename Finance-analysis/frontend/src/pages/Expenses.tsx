import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router'
import { useInfiniteQuery, useMutation, useQuery } from '@tanstack/react-query'
import { toast } from 'sonner'
import {
  Download,
  Filter,
  MessageSquareText,
  Pencil,
  Plus,
  ReceiptText,
  Search,
  Sparkles,
  Trash2,
  Users,
  Wand2,
  X,
} from 'lucide-react'
import clsx from 'clsx'
import { api, ApiError, download, errorMessage } from '@/lib/api'
import { formatDate, money, percent, plural, relativeDay } from '@/lib/format'
import { qk, useCategories, useInvalidateFinance, waitForJob } from '@/lib/queries'
import type { Expense, GroupShare, Page } from '@/lib/types'
import {
  Badge,
  Button,
  Card,
  ConfirmDialog,
  EmptyState,
  Input,
  PageHeader,
  Select,
  Skeleton,
  Tabs,
} from '@/components/ui'
import { CategoryChip, CategoryIcon } from '@/components/CategoryIcon'
import { ExpenseFormModal } from '@/components/ExpenseForm'
import { QuickAddModal } from '@/components/QuickAdd'

const PAGE = 25

function useDebounced<T>(value: T, ms = 300) {
  const [v, setV] = useState(value)
  useEffect(() => {
    const t = setTimeout(() => setV(value), ms)
    return () => clearTimeout(t)
  }, [value, ms])
  return v
}

export default function Expenses() {
  const [tab, setTab] = useState<'personal' | 'groups'>('personal')
  const [q, setQ] = useState('')
  const [categoryId, setCategoryId] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [sort, setSort] = useState('date_desc')
  const [showFilters, setShowFilters] = useState(false)
  const [editing, setEditing] = useState<Expense | null>(null)
  const [creating, setCreating] = useState(false)
  const [quick, setQuick] = useState(false)
  const [deleting, setDeleting] = useState<Expense | null>(null)
  const categories = useCategories()
  const invalidate = useInvalidateFinance()
  const dq = useDebounced(q)

  const filters = { q: dq, categoryId, dateFrom: from, dateTo: to, sort }
  const list = useInfiniteQuery({
    queryKey: [...qk.expenses, filters],
    queryFn: ({ pageParam }) => api<Page<Expense>>('/api/expenses', { query: { ...filters, limit: PAGE, offset: pageParam } }),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.offset + last.items.length < last.total ? last.offset + last.limit : undefined),
    enabled: tab === 'personal',
    placeholderData: (prev) => prev,
  })
  const shares = useQuery({
    queryKey: [...qk.groupShares, from, to],
    queryFn: () => api<GroupShare[]>('/api/expenses/group-shares', { query: { dateFrom: from, dateTo: to } }),
    enabled: tab === 'groups',
  })

  const items = useMemo(() => list.data?.pages.flatMap((p) => p.items) ?? [], [list.data])
  const total = list.data?.pages[0]?.total ?? 0
  const uncategorized = items.filter((e) => !e.categoryId).length

  // Групування за датою
  const grouped = useMemo(() => {
    if (!sort.startsWith('date')) return [{ date: '', items }]
    const m = new Map<string, Expense[]>()
    for (const e of items) {
      if (!m.has(e.date)) m.set(e.date, [])
      m.get(e.date)!.push(e)
    }
    return [...m.entries()].map(([date, its]) => ({ date, items: its }))
  }, [items, sort])

  const remove = useMutation({
    mutationFn: (e: Expense) => api(`/api/expenses/${e.id}`, { method: 'DELETE', query: { expectedVersion: e.version } }),
    onSuccess: () => {
      invalidate()
      setDeleting(null)
      toast.success('Витрату видалено')
    },
    onError: (err) => {
      if (err instanceof ApiError && err.code === 'VERSION_CONFLICT') {
        invalidate()
        toast.error('Витрату щойно змінили', { description: 'Дані оновлено — спробуйте ще раз.' })
      } else toast.error(errorMessage(err))
      setDeleting(null)
    },
  })

  const classify = useMutation({
    mutationFn: () => api<{ queued: number; jobIds: string[] }>('/api/expenses/classify-uncategorized', { method: 'POST' }),
    onSuccess: async (r) => {
      if (!r.queued) {
        toast.info('Усі витрати вже мають категорію')
        return
      }
      const id = toast.loading(`AI класифікує ${r.queued} ${plural(r.queued, 'витрату', 'витрати', 'витрат')}…`)
      const jobs = await Promise.all(r.jobIds.map((j) => waitForJob(j, 20_000)))
      invalidate()
      const applied = jobs.filter((j) => j?.applied).length
      toast.success(`Категоризовано: ${applied} з ${r.queued}`, {
        id,
        description: applied < r.queued ? 'Для решти модель не впевнена — оберіть категорію вручну.' : undefined,
      })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const activeFilters = [q, categoryId, from, to].filter(Boolean).length

  return (
    <>
      <PageHeader
        title="Витрати"
        subtitle={tab === 'personal' ? `${total} ${plural(total, 'запис', 'записи', 'записів')}` : 'Ваші частки у спільних витратах груп'}
        actions={
          <>
            <Button variant="outline" icon={<MessageSquareText className="size-4" />} onClick={() => setQuick(true)}>
              Текстом
            </Button>
            <Button icon={<Plus className="size-4" />} onClick={() => setCreating(true)}>
              Додати
            </Button>
          </>
        }
      />

      <Tabs
        value={tab}
        onChange={setTab}
        tabs={[
          { value: 'personal', label: 'Особисті', icon: <ReceiptText className="size-4" /> },
          { value: 'groups', label: 'Частки в групах', icon: <Users className="size-4" /> },
        ]}
      />

      <Card className="mb-4 p-3">
        <div className="flex flex-col gap-2 md:flex-row md:items-center">
          {tab === 'personal' && (
            <div className="relative flex-1">
              <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted" />
              <Input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Пошук за описом" className="pl-9" aria-label="Пошук" />
              {q && (
                <button onClick={() => setQ('')} className="absolute right-2 top-1/2 -translate-y-1/2 rounded p-1 text-muted hover:text-text cursor-pointer" aria-label="Очистити">
                  <X className="size-4" />
                </button>
              )}
            </div>
          )}
          <div className="flex flex-wrap items-center gap-2">
            <Button
              variant={showFilters || activeFilters ? 'soft' : 'outline'}
              icon={<Filter className="size-4" />}
              onClick={() => setShowFilters((s) => !s)}
            >
              Фільтри {activeFilters > 0 && `(${activeFilters})`}
            </Button>
            {tab === 'personal' && (
              <>
                <Select value={sort} onChange={(e) => setSort(e.target.value)} className="w-auto" aria-label="Сортування">
                  <option value="date_desc">Спочатку нові</option>
                  <option value="date_asc">Спочатку старі</option>
                  <option value="amount_desc">Найдорожчі</option>
                  <option value="amount_asc">Найдешевші</option>
                </Select>
                <Button
                  variant="outline"
                  icon={<Wand2 className="size-4" />}
                  loading={classify.isPending}
                  onClick={() => classify.mutate()}
                  title="Класифікувати всі витрати без категорії"
                >
                  <span className="hidden sm:inline">AI-категоризація</span>
                </Button>
                <Button
                  variant="outline"
                  icon={<Download className="size-4" />}
                  onClick={() => download('/api/export/expenses.csv', { dateFrom: from, dateTo: to }).catch((e) => toast.error(errorMessage(e)))}
                >
                  <span className="hidden sm:inline">CSV</span>
                </Button>
              </>
            )}
          </div>
        </div>
        {showFilters && (
          <div className="mt-3 grid gap-2 border-t border-border pt-3 sm:grid-cols-[1fr_auto_auto_auto]">
            {tab === 'personal' ? (
              <Select value={categoryId} onChange={(e) => setCategoryId(e.target.value)} aria-label="Категорія">
                <option value="">Усі категорії</option>
                <option value="none">Без категорії</option>
                {categories.data?.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
              </Select>
            ) : (
              <div />
            )}
            <Input type="date" value={from} max={to || undefined} onChange={(e) => setFrom(e.target.value)} aria-label="Від" className="sm:w-[160px]" />
            <Input type="date" value={to} min={from || undefined} onChange={(e) => setTo(e.target.value)} aria-label="До" className="sm:w-[160px]" />
            <Button
              variant="ghost"
              onClick={() => {
                setQ('')
                setCategoryId('')
                setFrom('')
                setTo('')
              }}
            >
              Скинути
            </Button>
          </div>
        )}
      </Card>

      {tab === 'personal' ? (
        <Card>
          {list.isLoading ? (
            <div className="space-y-2 p-4">
              {Array.from({ length: 6 }).map((_, i) => (
                <Skeleton key={i} className="h-14" />
              ))}
            </div>
          ) : items.length === 0 ? (
            <EmptyState
              icon={<ReceiptText className="size-6" />}
              title={activeFilters ? 'Нічого не знайдено' : 'Ще немає витрат'}
              text={activeFilters ? 'Спробуйте змінити фільтри.' : 'Додайте першу витрату — категорію визначить AI.'}
              action={
                !activeFilters && (
                  <Button icon={<Plus className="size-4" />} onClick={() => setCreating(true)}>
                    Додати витрату
                  </Button>
                )
              }
            />
          ) : (
            <div className={clsx('divide-y divide-border transition-opacity', list.isFetching && !list.isFetchingNextPage && 'opacity-70')}>
              {uncategorized > 0 && (
                <div className="flex flex-wrap items-center justify-between gap-2 bg-info-soft/60 px-4 py-2.5 text-[13px] text-info">
                  <span className="flex items-center gap-2">
                    <Sparkles className="size-4" /> {uncategorized} {plural(uncategorized, 'витрата', 'витрати', 'витрат')} без категорії на цій сторінці
                  </span>
                  <button onClick={() => classify.mutate()} className="font-semibold underline-offset-2 hover:underline cursor-pointer">
                    Класифікувати за допомогою AI
                  </button>
                </div>
              )}
              {grouped.map((g) => (
                <section key={g.date || 'all'}>
                  {g.date && (
                    <div className="sticky top-14 z-10 flex items-center justify-between bg-surface-2/95 px-4 py-1.5 text-xs font-semibold text-muted backdrop-blur lg:top-0">
                      <span>{relativeDay(g.date)}</span>
                      <span className="tabular">
                        {Object.entries(
                          g.items.reduce<Record<string, number>>((acc, e) => ({ ...acc, [e.currency]: (acc[e.currency] || 0) + Number(e.amount) }), {}),
                        )
                          .map(([c, v]) => money(v, c))
                          .join(' · ')}
                      </span>
                    </div>
                  )}
                  <ul>
                    {g.items.map((e) => (
                      <ExpenseRow key={e.id} e={e} showDate={!g.date} onEdit={() => setEditing(e)} onDelete={() => setDeleting(e)} />
                    ))}
                  </ul>
                </section>
              ))}
              {list.hasNextPage && (
                <div className="p-3 text-center">
                  <Button variant="ghost" loading={list.isFetchingNextPage} onClick={() => list.fetchNextPage()}>
                    Показати ще ({total - items.length})
                  </Button>
                </div>
              )}
            </div>
          )}
        </Card>
      ) : (
        <GroupSharesList data={shares.data} loading={shares.isLoading} />
      )}

      <ExpenseFormModal open={creating || !!editing} expense={editing} onClose={() => (setCreating(false), setEditing(null))} />
      <QuickAddModal open={quick} onClose={() => setQuick(false)} />
      <ConfirmDialog
        open={!!deleting}
        onClose={() => setDeleting(null)}
        onConfirm={() => deleting && remove.mutate(deleting)}
        loading={remove.isPending}
        danger
        title="Видалити витрату?"
        text={deleting ? `«${deleting.description}» на ${money(deleting.amount, deleting.currency)} буде видалено без можливості відновлення.` : ''}
        confirmLabel="Видалити"
      />
    </>
  )
}

function ExpenseRow({ e, showDate, onEdit, onDelete }: { e: Expense; showDate: boolean; onEdit: () => void; onDelete: () => void }) {
  const aiAccepted = e.prediction && e.category && e.prediction.suggestedCategoryId === e.categoryId
  return (
    <li className="group flex items-center gap-3 px-4 py-3 transition-colors hover:bg-surface-2/60">
      <CategoryIcon icon={e.category?.icon} color={e.category?.color} size={40} />
      <div className="min-w-0 flex-1">
        <button onClick={onEdit} className="block max-w-full truncate text-left text-sm font-medium hover:text-primary cursor-pointer">
          {e.description}
        </button>
        <div className="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-muted">
          {e.category ? (
            <CategoryChip name={e.category.name} color={e.category.color} icon={e.category.icon} />
          ) : (
            <Badge tone="info" icon={<Sparkles className="size-3" />}>
              Без категорії
            </Badge>
          )}
          {aiAccepted && (
            <span className="inline-flex items-center gap-0.5 text-primary-soft-fg" title={`Категорію запропонував AI (${e.prediction!.modelVersion})`}>
              <Sparkles className="size-3" /> AI {percent(e.prediction!.confidence * 100)}
            </span>
          )}
          {showDate && <span>{formatDate(e.date)}</span>}
        </div>
      </div>
      <div className="tabular text-right text-[15px] font-semibold">−{money(e.amount, e.currency)}</div>
      <div className="flex shrink-0 gap-0.5 opacity-100 transition-opacity md:opacity-0 md:group-hover:opacity-100 md:focus-within:opacity-100">
        <Button variant="ghost" size="icon-sm" onClick={onEdit} aria-label="Редагувати" className="hidden md:inline-flex">
          <Pencil className="size-4" />
        </Button>
        <Button variant="ghost" size="icon-sm" onClick={onDelete} aria-label="Видалити" className="hover:text-danger">
          <Trash2 className="size-4" />
        </Button>
      </div>
    </li>
  )
}

function GroupSharesList({ data, loading }: { data?: GroupShare[]; loading: boolean }) {
  if (loading)
    return (
      <Card className="space-y-2 p-4">
        {Array.from({ length: 4 }).map((_, i) => (
          <Skeleton key={i} className="h-14" />
        ))}
      </Card>
    )
  if (!data?.length)
    return (
      <Card>
        <EmptyState icon={<Users className="size-6" />} title="Немає часток у групах" text="Коли в групі з’являться спільні витрати з вашою участю, вони будуть тут." />
      </Card>
    )
  return (
    <Card className="divide-y divide-border">
      {data.map((s) => (
        <div key={s.expenseId} className="flex items-center gap-3 px-4 py-3">
          <CategoryIcon icon={s.category?.icon} color={s.category?.color} size={40} />
          <div className="min-w-0 flex-1">
            <div className="truncate text-sm font-medium">{s.description}</div>
            <div className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-muted">
              <Link to={`/groups/${s.groupId}`} className="inline-flex items-center gap-1 font-medium text-primary hover:underline">
                <Users className="size-3" /> {s.groupName}
              </Link>
              <span>· {formatDate(s.date)}</span>
              <span>· платив(-ла) {s.payerName}</span>
            </div>
          </div>
          <div className="text-right">
            <div className="tabular text-[15px] font-semibold">{money(s.shareAmount, s.currency)}</div>
            <div className="tabular text-xs text-muted">з {money(s.fullAmount, s.currency)}</div>
          </div>
        </div>
      ))}
    </Card>
  )
}

import { useState } from 'react'
import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import {
  AlertTriangle,
  ArrowDownRight,
  ArrowRight,
  ArrowUpRight,
  CalendarDays,
  PiggyBank,
  ReceiptText,
  Sparkles,
  TrendingUp,
  Users,
  Wallet,
} from 'lucide-react'
import clsx from 'clsx'
import { api } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { formatDate, money, percent, plural, relativeDay } from '@/lib/format'
import { qk } from '@/lib/queries'
import type { Dashboard as DashboardDto, Expense, Page } from '@/lib/types'
import { Badge, Button, Card, CardHeader, EmptyState, PageHeader, Progress, Select, Skeleton } from '@/components/ui'
import { CategoryLegend, DonutChart, TimelineChart } from '@/components/charts'
import { CategoryChip, CategoryIcon } from '@/components/CategoryIcon'
import { initialPeriod, PeriodPicker, type PeriodValue } from '@/components/PeriodPicker'
import { QuickAddModal } from '@/components/QuickAdd'

export function ChangeBadge({ value, invert = true }: { value: number | null; invert?: boolean }) {
  if (value === null || value === undefined) return <span className="text-muted">попередній період без витрат</span>
  const up = value > 0
  // Для витрат зростання — «погано» (червоне)
  const bad = invert ? up : !up
  return (
    <span className={clsx('inline-flex items-center gap-0.5 font-medium', value === 0 ? 'text-muted' : bad ? 'text-danger' : 'text-success')}>
      {up ? <ArrowUpRight className="size-3.5" /> : <ArrowDownRight className="size-3.5" />}
      {percent(Math.abs(value), 1)}
    </span>
  )
}

export default function Dashboard() {
  const { user } = useAuth()
  const [period, setPeriod] = useState<PeriodValue>(() => initialPeriod('month'))
  const [currency, setCurrency] = useState<string>('')
  const [quickOpen, setQuickOpen] = useState(false)
  const [quickText, setQuickText] = useState('')

  const dash = useQuery({
    queryKey: [...qk.dashboard, period.from, period.to, currency],
    queryFn: () =>
      api<DashboardDto>('/api/analytics/dashboard', { query: { dateFrom: period.from, dateTo: period.to, currency } }),
    placeholderData: (prev) => prev,
  })
  const recent = useQuery({
    queryKey: [...qk.expenses, 'recent'],
    queryFn: () => api<Page<Expense>>('/api/expenses', { query: { limit: 6, sort: 'date_desc' } }),
  })

  const d = dash.data
  const cur = d?.summary.currency || user?.preferredCurrency || 'UAH'
  const firstName = user?.displayName.split(' ')[0]
  const hour = new Date().getHours()
  const greeting = hour < 5 ? 'Доброї ночі' : hour < 12 ? 'Доброго ранку' : hour < 18 ? 'Доброго дня' : 'Доброго вечора'

  return (
    <>
      <PageHeader
        title={`${greeting}, ${firstName}`}
        subtitle={d ? `${formatDate(d.summary.period.dateFrom, true)} — ${formatDate(d.summary.period.dateTo, true)}` : ' '}
        actions={
          <>
            <PeriodPicker value={period} onChange={setPeriod} />
            {d && d.summary.availableCurrencies.length > 1 && (
              <Select value={cur} onChange={(e) => setCurrency(e.target.value)} className="w-[92px]" aria-label="Валюта">
                {d.summary.availableCurrencies.map((c) => (
                  <option key={c}>{c}</option>
                ))}
              </Select>
            )}
          </>
        }
      />

      {/* Швидке введення природною мовою */}
      <Card className="mb-6 overflow-hidden">
        <form
          className="flex flex-col gap-3 p-4 sm:flex-row sm:items-center"
          onSubmit={(e) => {
            e.preventDefault()
            setQuickOpen(true)
          }}
        >
          <div className="flex items-center gap-3">
            <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-gradient-to-br from-teal-400 to-teal-700 text-white">
              <Sparkles className="size-5" />
            </span>
            <div className="sm:hidden">
              <div className="text-sm font-semibold">Швидке додавання</div>
              <div className="text-xs text-muted">Напишіть, що купили — AI розбере</div>
            </div>
          </div>
          <input
            value={quickText}
            onChange={(e) => setQuickText(e.target.value)}
            placeholder="Напишіть, наприклад: «вчора кава 65 і таксі 230 грн»"
            className="h-11 w-full min-w-0 rounded-xl border border-border-strong bg-surface-2 sm:flex-1 px-4 text-sm placeholder:text-muted focus:border-primary focus:outline-none focus:ring-4 focus:ring-[var(--ring)]"
          />
          <Button type="submit" icon={<Sparkles className="size-4" />}>
            Розпізнати
          </Button>
        </form>
      </Card>

      {/* KPI */}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {!d ? (
          [0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-[132px] rounded-2xl" />)
        ) : (
          <>
            <Card className="p-5">
              <div className="flex items-center justify-between">
                <span className="text-[13px] font-medium text-muted">Витрачено</span>
                <span className="grid size-8 place-items-center rounded-lg bg-primary-soft text-primary-soft-fg">
                  <Wallet className="size-4" />
                </span>
              </div>
              <div className="tabular mt-2 font-display text-[26px] font-bold">{money(d.summary.totalAmount, cur)}</div>
              <div className="mt-1.5 flex items-center gap-1.5 text-[13px] text-muted">
                <ChangeBadge value={d.summary.changePercent} />
                {d.summary.changePercent != null && <span>до попереднього періоду</span>}
              </div>
            </Card>
            <Card className="p-5">
              <div className="flex items-center justify-between">
                <span className="text-[13px] font-medium text-muted">Бюджет на місяць</span>
                <span className="grid size-8 place-items-center rounded-lg bg-warning-soft text-warning">
                  <PiggyBank className="size-4" />
                </span>
              </div>
              {d.budget.monthlyBudget ? (
                <>
                  <div className="tabular mt-2 font-display text-[26px] font-bold">
                    {percent(d.budget.percent)}
                    <span className="ml-2 text-sm font-medium text-muted">з {money(d.budget.monthlyBudget, d.budget.currency, { whole: true })}</span>
                  </div>
                  <Progress value={d.budget.percent} className="mt-2.5" />
                  <div className="mt-2 text-[13px] text-muted">
                    {d.budget.remaining !== null && d.budget.remaining >= 0
                      ? `Залишок ${money(d.budget.remaining, d.budget.currency)}`
                      : `Перевищено на ${money(Math.abs(d.budget.remaining ?? 0), d.budget.currency)}`}
                  </div>
                </>
              ) : (
                <div className="mt-3">
                  <p className="text-sm text-muted">Бюджет не встановлено</p>
                  <Link to="/budgets" className="mt-2 inline-flex items-center gap-1 text-sm font-semibold text-primary hover:underline">
                    Встановити <ArrowRight className="size-3.5" />
                  </Link>
                </div>
              )}
            </Card>
            <Card className="p-5">
              <div className="flex items-center justify-between">
                <span className="text-[13px] font-medium text-muted">Середньо на день</span>
                <span className="grid size-8 place-items-center rounded-lg bg-info-soft text-info">
                  <CalendarDays className="size-4" />
                </span>
              </div>
              <div className="tabular mt-2 font-display text-[26px] font-bold">{money(d.summary.averagePerDay, cur)}</div>
              <div className="mt-1.5 text-[13px] text-muted">
                {d.summary.expenseCount} {plural(d.summary.expenseCount, 'витрата', 'витрати', 'витрат')} · найбільша{' '}
                {money(d.summary.largestExpense, cur)}
              </div>
            </Card>
            <Card className="p-5">
              <div className="flex items-center justify-between">
                <span className="text-[13px] font-medium text-muted">Частки в групах</span>
                <span className="grid size-8 place-items-center rounded-lg bg-[#f59e0b1f] text-[#d97706]">
                  <Users className="size-4" />
                </span>
              </div>
              <div className="tabular mt-2 font-display text-[26px] font-bold">{money(d.summary.groupShareAmount, cur)}</div>
              <div className="mt-1.5 text-[13px] text-muted">
                {d.groups.activeGroups} {plural(d.groups.activeGroups, 'активна група', 'активні групи', 'активних груп')}
                {d.groups.pendingConfirmations > 0 && (
                  <Badge tone="warning" className="ml-2">
                    {d.groups.pendingConfirmations} на підтвердження
                  </Badge>
                )}
              </div>
            </Card>
          </>
        )}
      </div>

      {/* Charts */}
      <div className="mt-6 grid gap-6 xl:grid-cols-3">
        <Card className="xl:col-span-2">
          <CardHeader
            title="Динаміка витрат"
            subtitle={
              <span className="flex flex-wrap items-center gap-x-4 gap-y-1">
                <span className="flex items-center gap-1.5">
                  <span className="size-2 rounded-full bg-primary" /> Особисті
                </span>
                <span className="flex items-center gap-1.5">
                  <span className="size-2 rounded-full bg-[#f59e0b]" /> Частки в групах
                </span>
              </span>
            }
            icon={<TrendingUp className="size-[18px]" />}
          />
          <div className="px-3 pb-4 pt-2">
            {d ? (
              <TimelineChart data={d.timeline} granularity={d.granularity} currency={cur} />
            ) : (
              <Skeleton className="mx-2 h-[260px]" />
            )}
          </div>
        </Card>
        <Card>
          <CardHeader
            title="За категоріями"
            action={
              <Link to="/analytics" className="text-[13px] font-medium text-primary hover:underline">
                Детальніше
              </Link>
            }
          />
          <div className="p-5 pt-3">
            {d ? (
              d.byCategory.length ? (
                <>
                  <DonutChart
                    items={d.byCategory.map((c) => ({ name: c.categoryName, value: c.totalAmount, color: c.color, icon: c.icon, percentage: c.percentage }))}
                    total={d.summary.totalAmount}
                    currency={cur}
                    height={190}
                  />
                  <div className="mt-5">
                    <CategoryLegend
                      items={d.byCategory.map((c) => ({ name: c.categoryName, value: c.totalAmount, color: c.color, icon: c.icon, percentage: c.percentage }))}
                      currency={cur}
                      limit={5}
                    />
                  </div>
                </>
              ) : (
                <EmptyState icon={<ReceiptText className="size-6" />} title="Витрат за період немає" text="Додайте першу витрату — тут з’явиться розподіл." />
              )
            ) : (
              <Skeleton className="h-[360px]" />
            )}
          </div>
        </Card>
      </div>

      <div className="mt-6 grid gap-6 xl:grid-cols-3">
        <Card className="xl:col-span-2">
          <CardHeader
            title="Останні витрати"
            action={
              <Link to="/expenses" className="inline-flex items-center gap-1 text-[13px] font-medium text-primary hover:underline">
                Усі витрати <ArrowRight className="size-3.5" />
              </Link>
            }
          />
          <div className="p-2 pt-3">
            {recent.isLoading ? (
              <div className="space-y-2 p-3">
                {[0, 1, 2, 3].map((i) => (
                  <Skeleton key={i} className="h-12" />
                ))}
              </div>
            ) : recent.data?.items.length ? (
              <ul>
                {recent.data.items.map((e) => (
                  <li key={e.id} className="flex items-center gap-3 rounded-xl px-3 py-2.5 hover:bg-surface-2">
                    <CategoryIcon icon={e.category?.icon} color={e.category?.color} size={38} />
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-sm font-medium">{e.description}</div>
                      <div className="mt-0.5 flex items-center gap-2 text-xs text-muted">
                        {relativeDay(e.date)}
                        {e.category ? (
                          <span className="truncate">· {e.category.name}</span>
                        ) : (
                          <Badge tone="info" icon={<Sparkles className="size-3" />}>
                            AI визначає…
                          </Badge>
                        )}
                      </div>
                    </div>
                    <div className="tabular text-right text-sm font-semibold">−{money(e.amount, e.currency)}</div>
                  </li>
                ))}
              </ul>
            ) : (
              <EmptyState icon={<ReceiptText className="size-6" />} title="Поки що порожньо" text="Додайте витрату кнопкою «Додати витрату»." />
            )}
          </div>
        </Card>

        <div className="space-y-6">
          {d && d.budget.warnings.length > 0 && (
            <Card className="border-warning/40">
              <CardHeader title="Попередження бюджету" icon={<AlertTriangle className="size-[18px]" />} />
              <ul className="space-y-3 p-5 pt-4">
                {d.budget.warnings.map((w, i) => (
                  <li key={i} className="text-sm">
                    <div className="flex items-center justify-between gap-2">
                      <span className={clsx('font-medium', w.level === 'EXCEEDED' ? 'text-danger' : 'text-warning')}>
                        {w.scope === 'TOTAL' ? 'Загальний бюджет' : w.categoryName}
                      </span>
                      <span className="tabular text-xs text-muted">{percent(w.percent)}</span>
                    </div>
                    <Progress value={w.percent} size="sm" className="mt-1.5" />
                    <div className="mt-1 text-xs text-muted">
                      {money(w.spent, d.budget.currency)} з {money(w.budget, d.budget.currency)}
                    </div>
                  </li>
                ))}
              </ul>
            </Card>
          )}
          <Card>
            <CardHeader
              title="Баланси в групах"
              action={
                <Link to="/groups" className="text-[13px] font-medium text-primary hover:underline">
                  Групи
                </Link>
              }
            />
            <div className="p-2 pt-3">
              {d?.groups.balances.length ? (
                <ul>
                  {d.groups.balances.slice(0, 5).map((g) => (
                    <li key={g.groupId}>
                      <Link to={`/groups/${g.groupId}`} className="flex items-center gap-3 rounded-xl px-3 py-2.5 hover:bg-surface-2">
                        <span className="grid size-9 place-items-center rounded-xl bg-surface-2 text-muted">
                          <Users className="size-4" />
                        </span>
                        <div className="min-w-0 flex-1">
                          <div className="truncate text-sm font-medium">{g.groupName}</div>
                          <div className="text-xs text-muted">
                            {g.status === 'CLOSED' ? 'Завершена' : g.balance > 0 ? 'Вам винні' : g.balance < 0 ? 'Ви винні' : 'Розраховано'}
                          </div>
                        </div>
                        <span
                          className={clsx(
                            'tabular text-sm font-semibold',
                            g.balance > 0 ? 'text-success' : g.balance < 0 ? 'text-danger' : 'text-muted',
                          )}
                        >
                          {money(g.balance, g.currency, { signed: true })}
                        </span>
                      </Link>
                    </li>
                  ))}
                </ul>
              ) : (
                <EmptyState
                  className="py-8"
                  icon={<Users className="size-6" />}
                  title="Немає активних груп"
                  text="Створіть групу для поїздки чи спільного житла."
                />
              )}
            </div>
          </Card>
          {d && d.topExpenses.length > 0 && (
            <Card>
              <CardHeader title="Найбільші витрати періоду" />
              <ul className="space-y-2.5 p-5 pt-4">
                {d.topExpenses.slice(0, 4).map((t) => (
                  <li key={t.expenseId + t.source} className="flex items-center justify-between gap-3 text-sm">
                    <div className="min-w-0">
                      <div className="truncate font-medium">{t.description}</div>
                      <div className="mt-0.5 flex items-center gap-1.5">
                        {t.category && <CategoryChip name={t.category.name} color={t.category.color} icon={t.category.icon} />}
                        {t.source === 'GROUP' && <Badge tone="warning">група</Badge>}
                      </div>
                    </div>
                    <span className="tabular shrink-0 font-semibold">{money(t.amount, cur)}</span>
                  </li>
                ))}
              </ul>
            </Card>
          )}
        </div>
      </div>

      <QuickAddModal
        key={quickOpen ? quickText : 'closed'}
        open={quickOpen}
        initialText={quickText}
        onClose={() => {
          setQuickOpen(false)
          setQuickText('')
        }}
      />
    </>
  )
}

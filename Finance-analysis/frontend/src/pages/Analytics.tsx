import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { toast } from 'sonner'
import { ArrowDownRight, ArrowUpRight, BarChart3, Download, GitCompareArrows, Layers, PieChart } from 'lucide-react'
import clsx from 'clsx'
import { api, download, errorMessage } from '@/lib/api'
import { formatDate, money, percent, plural } from '@/lib/format'
import { qk } from '@/lib/queries'
import type { Dashboard } from '@/lib/types'
import { Badge, Button, Card, CardHeader, EmptyState, PageHeader, Segmented, Select, Skeleton } from '@/components/ui'
import { DonutChart, TimelineChart } from '@/components/charts'
import { CategoryIcon } from '@/components/CategoryIcon'
import { initialPeriod, PeriodPicker, type PeriodValue } from '@/components/PeriodPicker'
import { ChangeBadge } from './Dashboard'

type Gran = 'auto' | 'day' | 'week' | 'month'

export default function Analytics() {
  const [period, setPeriod] = useState<PeriodValue>(() => initialPeriod('3m'))
  const [currency, setCurrency] = useState('')
  const [gran, setGran] = useState<Gran>('auto')

  const q = useQuery({
    queryKey: [...qk.analytics, period.from, period.to, currency, gran],
    queryFn: () =>
      api<Dashboard>('/api/analytics/dashboard', {
        query: { dateFrom: period.from, dateTo: period.to, currency, granularity: gran === 'auto' ? '' : gran },
      }),
    placeholderData: (prev) => prev,
  })
  const d = q.data
  const cur = d?.summary.currency || 'UAH'
  const others = d ? Object.entries(d.summary.totalsByCurrency).filter(([c, v]) => c !== cur && v > 0) : []
  const maxCompare = d ? Math.max(1, ...d.comparison.map((r) => Math.max(r.current, r.previous))) : 1

  return (
    <>
      <PageHeader
        title="Аналітика"
        subtitle={
          d
            ? `${formatDate(d.summary.period.dateFrom, true)} — ${formatDate(d.summary.period.dateTo, true)} · порівняння з ${formatDate(d.summary.previousPeriod.dateFrom, true)} — ${formatDate(d.summary.previousPeriod.dateTo, true)}`
            : ' '
        }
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
            <Button
              variant="outline"
              icon={<Download className="size-4" />}
              onClick={() =>
                download('/api/export/analytics.csv', { dateFrom: period.from, dateTo: period.to, currency: cur }).catch((e) =>
                  toast.error(errorMessage(e)),
                )
              }
            >
              CSV
            </Button>
          </>
        }
      />

      {others.length > 0 && (
        <div className="mb-4 flex flex-wrap items-center gap-2 rounded-xl bg-info-soft px-4 py-2.5 text-[13px] text-info">
          <Layers className="size-4" />
          Суми в різних валютах не змішуються. Також за період:
          {others.map(([c, v]) => (
            <button key={c} onClick={() => setCurrency(c)} className="font-semibold underline-offset-2 hover:underline cursor-pointer">
              {money(v, c)}
            </button>
          ))}
        </div>
      )}

      <div className="grid grid-cols-2 gap-4 xl:grid-cols-4">
        {!d ? (
          [0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-[120px] rounded-2xl" />)
        ) : (
          <>
            <Card className="p-5">
              <div className="text-[13px] font-medium text-muted">Усього витрачено</div>
              <div className="tabular mt-2 font-display text-2xl font-bold">{money(d.summary.totalAmount, cur)}</div>
              <div className="mt-1.5 text-[13px]">
                <ChangeBadge value={d.summary.changePercent} />
              </div>
            </Card>
            <Card className="p-5">
              <div className="text-[13px] font-medium text-muted">Попередній період</div>
              <div className="tabular mt-2 font-display text-2xl font-bold">{money(d.summary.previousPeriodTotal, cur)}</div>
              <div className="mt-1.5 text-[13px] text-muted">{d.summary.previousPeriod.days} дн.</div>
            </Card>
            <Card className="p-5">
              <div className="text-[13px] font-medium text-muted">Середньо на день</div>
              <div className="tabular mt-2 font-display text-2xl font-bold">{money(d.summary.averagePerDay, cur)}</div>
              <div className="mt-1.5 text-[13px] text-muted">
                {d.summary.expenseCount} {plural(d.summary.expenseCount, 'витрата', 'витрати', 'витрат')}
              </div>
            </Card>
            <Card className="p-5">
              <div className="text-[13px] font-medium text-muted">Особисті / групи</div>
              <div className="tabular mt-2 font-display text-2xl font-bold">
                {percent(d.summary.totalAmount ? (d.summary.personalAmount / d.summary.totalAmount) * 100 : 0)}
                <span className="text-base text-muted"> / </span>
                {percent(d.summary.totalAmount ? (d.summary.groupShareAmount / d.summary.totalAmount) * 100 : 0)}
              </div>
              <div className="mt-2.5 flex h-2 overflow-hidden rounded-full bg-surface-3">
                <div className="bg-primary" style={{ width: `${d.summary.totalAmount ? (d.summary.personalAmount / d.summary.totalAmount) * 100 : 0}%` }} />
                <div className="bg-[#f59e0b]" style={{ width: `${d.summary.totalAmount ? (d.summary.groupShareAmount / d.summary.totalAmount) * 100 : 0}%` }} />
              </div>
            </Card>
          </>
        )}
      </div>

      <Card className="mt-6">
        <CardHeader
          title="Динаміка витрат"
          icon={<BarChart3 className="size-[18px]" />}
          action={
            <Segmented
              size="sm"
              value={gran}
              onChange={setGran}
              options={[
                { value: 'auto', label: 'Авто' },
                { value: 'day', label: 'Дні' },
                { value: 'week', label: 'Тижні' },
                { value: 'month', label: 'Місяці' },
              ]}
            />
          }
        />
        <div className="px-3 pb-4 pt-3">
          {d ? <TimelineChart data={d.timeline} granularity={d.granularity} currency={cur} height={300} /> : <Skeleton className="mx-2 h-[300px]" />}
        </div>
      </Card>

      <div className="mt-6 grid gap-6 xl:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
        <Card>
          <CardHeader title="Структура витрат" icon={<PieChart className="size-[18px]" />} />
          <div className="p-5">
            {!d ? (
              <Skeleton className="h-[260px]" />
            ) : d.byCategory.length ? (
              <DonutChart
                items={d.byCategory.map((c) => ({ name: c.categoryName, value: c.totalAmount, color: c.color, icon: c.icon, percentage: c.percentage }))}
                total={d.summary.totalAmount}
                currency={cur}
                height={260}
              />
            ) : (
              <EmptyState title="Немає даних" text="За обраний період витрат не знайдено." />
            )}
          </div>
        </Card>
        <Card>
          <CardHeader title="Категорії" subtitle="Сума, кількість і частка" />
          <div className="scrollbar-thin overflow-x-auto p-2 pt-3">
            <table className="w-full min-w-[420px] text-sm">
              <thead>
                <tr className="text-left text-xs text-muted">
                  <th className="px-3 py-2 font-medium">Категорія</th>
                  <th className="px-3 py-2 text-right font-medium">К-сть</th>
                  <th className="px-3 py-2 text-right font-medium">Сума</th>
                  <th className="w-[30%] px-3 py-2 font-medium">Частка</th>
                </tr>
              </thead>
              <tbody>
                {d?.byCategory.map((c) => (
                  <tr key={c.categoryName} className="border-t border-border">
                    <td className="px-3 py-2.5">
                      <span className="flex items-center gap-2.5">
                        <CategoryIcon icon={c.icon} color={c.color} size={28} className="rounded-lg" />
                        <span className="font-medium">{c.categoryName}</span>
                      </span>
                    </td>
                    <td className="tabular px-3 py-2.5 text-right text-muted">{c.count}</td>
                    <td className="tabular px-3 py-2.5 text-right font-semibold">{money(c.totalAmount, cur)}</td>
                    <td className="px-3 py-2.5">
                      <div className="flex items-center gap-2">
                        <div className="h-1.5 flex-1 overflow-hidden rounded-full bg-surface-3">
                          <div className="h-full rounded-full" style={{ width: `${c.percentage}%`, background: c.color }} />
                        </div>
                        <span className="tabular w-12 text-right text-xs text-muted">{percent(c.percentage, 1)}</span>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
      </div>

      <Card className="mt-6">
        <CardHeader
          title="Порівняння з попереднім періодом"
          subtitle="Як змінилися витрати за кожною категорією"
          icon={<GitCompareArrows className="size-[18px]" />}
        />
        <div className="p-2 pt-3">
          {!d ? (
            <Skeleton className="m-3 h-40" />
          ) : d.comparison.length === 0 ? (
            <EmptyState title="Немає даних для порівняння" />
          ) : (
            <ul className="divide-y divide-border">
              {d.comparison.map((r) => (
                <li key={r.categoryName} className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-4 gap-y-2 px-3 py-3 md:grid-cols-[220px_minmax(0,1fr)_120px_110px]">
                  <span className="flex min-w-0 items-center gap-2.5">
                    <CategoryIcon icon={r.icon} color={r.color} size={28} className="rounded-lg" />
                    <span className="truncate text-sm font-medium">{r.categoryName}</span>
                  </span>
                  <div className="order-3 col-span-2 space-y-1 md:order-none md:col-span-1">
                    <div className="flex items-center gap-2">
                      <div className="h-2 rounded-full" style={{ width: `${(r.current / maxCompare) * 100}%`, background: r.color, minWidth: r.current ? 4 : 0 }} />
                      <span className="tabular text-xs font-medium">{money(r.current, cur)}</span>
                    </div>
                    <div className="flex items-center gap-2">
                      <div className="h-2 rounded-full bg-border-strong" style={{ width: `${(r.previous / maxCompare) * 100}%`, minWidth: r.previous ? 4 : 0 }} />
                      <span className="tabular text-xs text-muted">{money(r.previous, cur)}</span>
                    </div>
                  </div>
                  <span
                    className={clsx(
                      'tabular hidden text-right text-sm font-semibold md:block',
                      r.difference > 0 ? 'text-danger' : r.difference < 0 ? 'text-success' : 'text-muted',
                    )}
                  >
                    {money(r.difference, cur, { signed: true })}
                  </span>
                  <span className="text-right">
                    {r.changePercent === null ? (
                      <Badge tone="info">нова</Badge>
                    ) : (
                      <Badge tone={r.changePercent > 0 ? 'danger' : r.changePercent < 0 ? 'success' : 'neutral'}>
                        {r.changePercent > 0 ? <ArrowUpRight className="size-3" /> : <ArrowDownRight className="size-3" />}
                        {percent(Math.abs(r.changePercent), 1)}
                      </Badge>
                    )}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </div>
      </Card>
    </>
  )
}

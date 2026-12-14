import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { compact, formatPeriodLabel, money, percent } from '@/lib/format'
import { CategoryIcon } from './CategoryIcon'

const axisProps = {
  tick: { fill: 'var(--muted)', fontSize: 12 },
  axisLine: false,
  tickLine: false,
} as const

function TooltipBox({ title, rows }: { title: string; rows: { label: string; value: string; color?: string }[] }) {
  return (
    <div className="rounded-xl border border-border bg-surface px-3 py-2 text-[13px] shadow-pop">
      <div className="mb-1 font-semibold">{title}</div>
      {rows.map((r) => (
        <div key={r.label} className="flex items-center justify-between gap-6">
          <span className="flex items-center gap-1.5 text-muted">
            {r.color && <span className="size-2 rounded-full" style={{ background: r.color }} />}
            {r.label}
          </span>
          <span className="tabular font-medium">{r.value}</span>
        </div>
      ))}
    </div>
  )
}

/** Динаміка витрат: особисті + частки в групах (стовпчики з накопиченням — без вигаданих проміжних значень). */
export function TimelineChart({
  data,
  granularity,
  currency,
  height = 260,
}: {
  data: { period: string; personal: number; group: number; amount: number }[]
  granularity: string
  currency: string
  height?: number
}) {
  const many = data.length > 40
  return (
    <ResponsiveContainer width="100%" height={height}>
      <BarChart data={data} margin={{ top: 10, right: 8, left: -8, bottom: 0 }} barCategoryGap={many ? '12%' : '22%'}>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" />
        <XAxis
          dataKey="period"
          {...axisProps}
          tickFormatter={(v: string) => formatPeriodLabel(v, granularity)}
          minTickGap={24}
        />
        <YAxis {...axisProps} tickFormatter={(v: number) => compact(v)} width={56} />
        <Tooltip
          cursor={{ fill: 'var(--surface-2)' }}
          content={({ active, payload, label }) => {
            if (!active || !payload?.length) return null
            const p = payload[0].payload as { personal: number; group: number; amount: number }
            return (
              <TooltipBox
                title={granularity === 'week' ? `Тиждень з ${formatPeriodLabel(String(label), 'day')}` : formatPeriodLabel(String(label), granularity)}
                rows={[
                  { label: 'Особисті', value: money(p.personal, currency), color: 'var(--primary)' },
                  { label: 'Частки в групах', value: money(p.group, currency), color: '#f59e0b' },
                  { label: 'Разом', value: money(p.amount, currency) },
                ]}
              />
            )
          }}
        />
        <Bar dataKey="personal" stackId="t" fill="var(--primary)" maxBarSize={44} />
        <Bar dataKey="group" stackId="t" fill="#f59e0b" radius={[5, 5, 0, 0]} maxBarSize={44} />
      </BarChart>
    </ResponsiveContainer>
  )
}

export interface DonutItem {
  name: string
  value: number
  color: string
  icon?: string
  percentage?: number
}

export function DonutChart({
  items,
  currency,
  total,
  height = 220,
  label = 'Разом',
}: {
  items: DonutItem[]
  currency: string
  total: number
  height?: number
  label?: string
}) {
  return (
    <div className="relative" style={{ height }}>
      <ResponsiveContainer width="100%" height="100%">
        <PieChart>
          <Pie
            data={items.length ? items : [{ name: '—', value: 1, color: 'var(--surface-3)' }]}
            dataKey="value"
            nameKey="name"
            innerRadius="68%"
            outerRadius="96%"
            paddingAngle={items.length > 1 ? 2 : 0}
            cornerRadius={6}
            stroke="none"
            isAnimationActive
          >
            {(items.length ? items : [{ color: 'var(--surface-3)' }]).map((it, i) => (
              <Cell key={i} fill={it.color} />
            ))}
          </Pie>
          {items.length > 0 && (
            <Tooltip
              content={({ active, payload }) => {
                if (!active || !payload?.length) return null
                const p = payload[0].payload as DonutItem
                return (
                  <TooltipBox
                    title={p.name}
                    rows={[
                      { label: 'Сума', value: money(p.value, currency), color: p.color },
                      ...(p.percentage !== undefined ? [{ label: 'Частка', value: percent(p.percentage, 1) }] : []),
                    ]}
                  />
                )
              }}
            />
          )}
        </PieChart>
      </ResponsiveContainer>
      <div className="pointer-events-none absolute inset-0 grid place-items-center">
        <div className="text-center">
          <div className="text-xs text-muted">{label}</div>
          <div className="tabular font-display text-lg font-bold">{money(total, currency, { whole: total >= 10000 })}</div>
        </div>
      </div>
    </div>
  )
}

export function CategoryLegend({ items, currency, limit = 6 }: { items: DonutItem[]; currency: string; limit?: number }) {
  return (
    <ul className="space-y-2.5">
      {items.slice(0, limit).map((it) => (
        <li key={it.name} className="flex items-center gap-3">
          <CategoryIcon icon={it.icon} color={it.color} size={30} />
          <div className="min-w-0 flex-1">
            <div className="flex items-center justify-between gap-2 text-sm">
              <span className="truncate font-medium">{it.name}</span>
              <span className="tabular shrink-0 font-semibold">{money(it.value, currency)}</span>
            </div>
            <div className="mt-1 flex items-center gap-2">
              <div className="h-1.5 flex-1 overflow-hidden rounded-full bg-surface-3">
                <div className="h-full rounded-full" style={{ width: `${it.percentage ?? 0}%`, background: it.color }} />
              </div>
              <span className="tabular w-11 text-right text-xs text-muted">{percent(it.percentage, 1)}</span>
            </div>
          </div>
        </li>
      ))}
    </ul>
  )
}

/** Порівняння «сплатив / частка» по учасниках групи. */
export function MemberBarChart({
  data,
  currency,
  height = 260,
}: {
  data: { displayName: string; paid: number; share: number }[]
  currency: string
  height?: number
}) {
  return (
    <ResponsiveContainer width="100%" height={height}>
      <BarChart data={data} margin={{ top: 10, right: 8, left: -8, bottom: 0 }} barGap={4}>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" />
        <XAxis dataKey="displayName" {...axisProps} tickFormatter={(v: string) => v.split(' ')[0]} />
        <YAxis {...axisProps} tickFormatter={(v: number) => compact(v)} width={56} />
        <Tooltip
          cursor={{ fill: 'var(--surface-2)' }}
          content={({ active, payload, label }) => {
            if (!active || !payload?.length) return null
            const p = payload[0].payload as { paid: number; share: number }
            return (
              <TooltipBox
                title={String(label)}
                rows={[
                  { label: 'Сплатив(-ла)', value: money(p.paid, currency), color: 'var(--primary)' },
                  { label: 'Частка', value: money(p.share, currency), color: '#f59e0b' },
                ]}
              />
            )
          }}
        />
        <Bar dataKey="paid" fill="var(--primary)" radius={[6, 6, 0, 0]} maxBarSize={36} />
        <Bar dataKey="share" fill="#f59e0b" radius={[6, 6, 0, 0]} maxBarSize={36} />
      </BarChart>
    </ResponsiveContainer>
  )
}

export function SimpleBarChart({
  data,
  currency,
  granularity,
  height = 220,
}: {
  data: { period: string; amount: number }[]
  currency: string
  granularity: string
  height?: number
}) {
  return (
    <ResponsiveContainer width="100%" height={height}>
      <BarChart data={data} margin={{ top: 10, right: 8, left: -8, bottom: 0 }}>
        <CartesianGrid vertical={false} stroke="var(--chart-grid)" />
        <XAxis dataKey="period" {...axisProps} tickFormatter={(v: string) => formatPeriodLabel(v, granularity)} minTickGap={16} />
        <YAxis {...axisProps} tickFormatter={(v: number) => compact(v)} width={56} />
        <Tooltip
          cursor={{ fill: 'var(--surface-2)' }}
          content={({ active, payload, label }) => {
            if (!active || !payload?.length) return null
            return (
              <TooltipBox
                title={formatPeriodLabel(String(label), granularity)}
                rows={[{ label: 'Витрачено', value: money(Number(payload[0].value), currency), color: 'var(--primary)' }]}
              />
            )
          }}
        />
        <Bar dataKey="amount" fill="var(--primary)" radius={[6, 6, 0, 0]} maxBarSize={40} />
      </BarChart>
    </ResponsiveContainer>
  )
}

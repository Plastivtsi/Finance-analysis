import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Activity, Archive, BrainCircuit, CheckCircle2, Database, RefreshCw, Search, Shield, Sparkles, Users, XCircle } from 'lucide-react'
import clsx from 'clsx'
import { api, ApiError, errorMessage } from '@/lib/api'
import { useUser } from '@/lib/auth'
import { formatDate, formatDateTime, money, percent } from '@/lib/format'
import type { AdminOverview, AdminUser, BackupInfo, BackupList, EvaluationReport, ModelInfo } from '@/lib/types'
import { Avatar, Badge, Button, Card, CardHeader, EmptyState, Input, PageHeader, Segmented, Skeleton, Stat, Tabs } from '@/components/ui'

type Tab = 'overview' | 'ml' | 'users'

export default function Admin() {
  const [tab, setTab] = useState<Tab>('overview')
  return (
    <>
      <PageHeader title="Адміністрування" subtitle="Стан системи, якість ML-моделі та користувачі" />
      <Tabs
        value={tab}
        onChange={setTab}
        tabs={[
          { value: 'overview', label: 'Огляд', icon: <Activity className="size-4" /> },
          { value: 'ml', label: 'ML-модель', icon: <BrainCircuit className="size-4" /> },
          { value: 'users', label: 'Користувачі', icon: <Users className="size-4" /> },
        ]}
      />
      {tab === 'overview' && <OverviewTab />}
      {tab === 'ml' && <MlTab />}
      {tab === 'users' && <UsersTab />}
    </>
  )
}

const JOB_LABEL: Record<string, string> = {
  QUEUED: 'у черзі',
  RUNNING: 'виконуються',
  RETRY_WAIT: 'очікують повтору',
  DONE: 'виконано',
  FAILED: 'помилка',
  SUPERSEDED: 'замінено новішими',
}

function OverviewTab() {
  const q = useQuery({ queryKey: ['admin', 'overview'], queryFn: () => api<AdminOverview>('/api/admin/overview'), refetchInterval: 15_000 })
  const o = q.data
  if (!o)
    return (
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        {Array.from({ length: 8 }).map((_, i) => (
          <Skeleton key={i} className="h-28 rounded-2xl" />
        ))}
      </div>
    )
  const jobs = Object.entries(o.classificationJobs)
  const jobsTotal = jobs.reduce((s, [, v]) => s + v, 0)
  return (
    <div className="space-y-6">
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <Stat label="Користувачі" value={o.usersActive} hint={`${o.usersVerified} підтвердили email · ${o.usersTotal} усього`} icon={<Users className="size-4" />} />
        <Stat label="Групи" value={o.groupsActive} hint={`активних · ${o.groupsClosed} завершених`} icon={<Users className="size-4" />} tone="warning" />
        <Stat label="Витрати" value={o.personalExpenses + o.groupExpenses} hint={`${o.personalExpenses} особистих · ${o.groupExpenses} групових`} icon={<Database className="size-4" />} tone="info" />
        <Stat label="Погашено боргів" value={money(o.confirmedSettlements, 'UAH', { whole: true })} hint="підтверджені погашення" icon={<Shield className="size-4" />} tone="success" />
      </div>
      <div className="grid gap-6 lg:grid-cols-2">
        <Card>
          <CardHeader title="Якість AI у продакшені" subtitle="Як користувачі реагують на пропозиції категорій" icon={<Sparkles className="size-[18px]" />} />
          <div className="p-5">
            <div className="flex items-end gap-3">
              <span className="tabular font-display text-4xl font-extrabold">{o.mlAcceptanceRate === null ? '—' : percent(o.mlAcceptanceRate, 1)}</span>
              <span className="pb-1.5 text-sm text-muted">пропозицій прийнято</span>
            </div>
            <div className="mt-4 flex h-2.5 overflow-hidden rounded-full bg-surface-3">
              <div className="bg-success" style={{ width: `${(o.mlAccepted / Math.max(1, o.mlAccepted + o.mlCorrected)) * 100}%` }} />
              <div className="bg-warning" style={{ width: `${(o.mlCorrected / Math.max(1, o.mlAccepted + o.mlCorrected)) * 100}%` }} />
            </div>
            <div className="mt-2 flex justify-between text-xs text-muted">
              <span>прийнято: {o.mlAccepted}</span>
              <span>виправлено: {o.mlCorrected}</span>
            </div>
            <div className="mt-4 grid grid-cols-2 gap-3 text-sm">
              <div className="rounded-xl bg-surface-2 p-3">
                <div className="text-xs text-muted">Модель</div>
                <div className="truncate font-mono text-[13px] font-semibold">{o.modelVersion || '—'}</div>
              </div>
              <div className="rounded-xl bg-surface-2 p-3">
                <div className="text-xs text-muted">Зразки для донавчання</div>
                <div className="font-semibold">{o.feedbackSamples}</div>
              </div>
            </div>
          </div>
        </Card>
        <Card>
          <CardHeader title="Черга класифікації (CF-05)" subtitle="Фонові задачі визначення категорій" icon={<Activity className="size-[18px]" />} />
          <div className="p-5">
            {jobsTotal === 0 ? (
              <p className="py-6 text-center text-sm text-muted">Задач ще не було</p>
            ) : (
              <ul className="space-y-3">
                {jobs.map(([k, v]) => (
                  <li key={k}>
                    <div className="mb-1 flex justify-between text-sm">
                      <span>{JOB_LABEL[k] || k}</span>
                      <span className="tabular font-semibold">{v}</span>
                    </div>
                    <div className="h-1.5 overflow-hidden rounded-full bg-surface-3">
                      <div
                        className={clsx('h-full rounded-full', k === 'DONE' ? 'bg-success' : k === 'FAILED' ? 'bg-danger' : k === 'SUPERSEDED' ? 'bg-muted' : 'bg-info')}
                        style={{ width: `${(v / jobsTotal) * 100}%` }}
                      />
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </Card>
      </div>
      <BackupsCard />
    </div>
  )
}

function BackupsCard() {
  const qc = useQueryClient()
  const q = useQuery({ queryKey: ['admin', 'backups'], queryFn: () => api<BackupList>('/api/admin/backups') })
  const run = useMutation({
    mutationFn: () => api<BackupInfo>('/api/admin/backups', { method: 'POST' }),
    onSuccess: (b) => {
      qc.invalidateQueries({ queryKey: ['admin', 'backups'] })
      if (b.verified) toast.success('Резервну копію створено й перевірено', { description: b.verification })
      else toast.error('Копію створено, але перевірка не пройшла', { description: b.verification })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const kb = (n: number) => (n > 1024 * 1024 ? `${(n / 1024 / 1024).toFixed(1)} МБ` : `${Math.max(1, Math.round(n / 1024))} КБ`)
  return (
    <Card>
      <CardHeader
        title="Резервні копії (NFR-10)"
        subtitle={q.data?.note}
        icon={<Archive className="size-[18px]" />}
        action={
          q.data?.supported && (
            <Button size="sm" variant="outline" icon={<Archive className="size-4" />} loading={run.isPending} onClick={() => run.mutate()}>
              Створити зараз
            </Button>
          )
        }
      />
      <div className="p-5 pt-4">
        {!q.data ? (
          <Skeleton className="h-16" />
        ) : !q.data.items.length ? (
          <p className="py-4 text-center text-sm text-muted">{q.data.supported ? 'Копій ще немає — перша з’явиться вночі або після натискання «Створити зараз».' : q.data.note}</p>
        ) : (
          <ul className="divide-y divide-border">
            {q.data.items.map((b) => (
              <li key={b.name} className="flex items-center gap-3 py-2.5 text-sm">
                {b.verified ? <CheckCircle2 className="size-4 shrink-0 text-success" /> : <XCircle className="size-4 shrink-0 text-danger" />}
                <div className="min-w-0 flex-1">
                  <div className="truncate font-mono text-[13px]">{b.name}</div>
                  <div className="truncate text-xs text-muted">{b.verification}</div>
                </div>
                <span className="shrink-0 text-xs text-muted">{kb(b.sizeBytes)}</span>
                <span className="hidden shrink-0 text-xs text-muted sm:inline">{formatDateTime(b.createdAt)}</span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </Card>
  )
}

function MlTab() {
  const qc = useQueryClient()
  const [dataset, setDataset] = useState<'synthetic' | 'handwritten'>('handwritten')
  const q = useQuery({
    queryKey: ['admin', 'ml'],
    queryFn: () => api<ModelInfo>('/api/admin/ml'),
    retry: (n, e) => !(e instanceof ApiError && e.status === 503) && n < 2,
  })
  const retrain = useMutation({
    mutationFn: () => api<ModelInfo>('/api/admin/ml/retrain', { method: 'POST' }),
    onSuccess: (m) => {
      qc.setQueryData(['admin', 'ml'], m)
      qc.invalidateQueries({ queryKey: ['admin', 'overview'] })
      toast.success(`Модель ${m.version} навчено`, { description: `Macro-F1: ${m.handwrittenTest.macroF1.toFixed(3)} · ${m.trainingMillis} мс` })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const m = q.data
  if (q.isError)
    return (
      <Card>
        <EmptyState icon={<BrainCircuit className="size-6" />} title="Модель ще не готова" text={errorMessage(q.error)} action={<Button onClick={() => q.refetch()}>Оновити</Button>} />
      </Card>
    )
  if (!m) return <Skeleton className="h-96 rounded-2xl" />
  const report: EvaluationReport = dataset === 'synthetic' ? m.syntheticTest : m.handwrittenTest
  const target = 0.8

  return (
    <div className="space-y-6">
      <Card className="p-5">
        <div className="flex flex-col gap-4 lg:flex-row lg:items-center lg:justify-between">
          <div className="flex items-center gap-4">
            <span className="grid size-12 place-items-center rounded-2xl bg-gradient-to-br from-teal-400 to-teal-700 text-white">
              <BrainCircuit className="size-6" />
            </span>
            <div>
              <div className="font-mono text-sm font-semibold">{m.version}</div>
              <div className="text-[13px] text-muted">{m.algorithm}</div>
              <div className="text-xs text-muted">
                навчено {formatDateTime(m.trainedAt)} за {m.trainingMillis} мс · {m.trainSize} прикладів ({m.feedbackSamples} від користувачів) · {m.features} ознак
              </div>
            </div>
          </div>
          <Button variant="outline" icon={<RefreshCw className="size-4" />} loading={retrain.isPending} onClick={() => retrain.mutate()}>
            Перенавчити
          </Button>
        </div>
      </Card>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <Segmented
          value={dataset}
          onChange={setDataset}
          options={[
            { value: 'handwritten', label: 'Рукописний тест' },
            { value: 'synthetic', label: 'Синтетичний тест' },
          ]}
        />
        <span className="text-xs text-muted">
          {report.dataset} · {report.size} прикладів
        </span>
      </div>

      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <Card className={clsx('p-5', report.macroF1 >= target ? 'border-success/40' : 'border-danger/40')}>
          <div className="text-[13px] text-muted">Macro-F1</div>
          <div className={clsx('tabular mt-1 font-display text-3xl font-extrabold', report.macroF1 >= target ? 'text-success' : 'text-danger')}>{report.macroF1.toFixed(3)}</div>
          <div className="mt-1 text-xs text-muted">ціль ≥ {target.toFixed(2)} (NFR)</div>
        </Card>
        <Stat label="Accuracy" value={report.accuracy.toFixed(3)} />
        <Stat label="Macro precision" value={report.macroPrecision.toFixed(3)} />
        <Stat label="Macro recall" value={report.macroRecall.toFixed(3)} />
      </div>

      <div className="grid gap-6 xl:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
        <Card>
          <CardHeader title="Метрики за класами" />
          <div className="scrollbar-thin overflow-x-auto p-2 pt-3">
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs text-muted">
                  <th className="px-3 py-2 font-medium">Клас</th>
                  <th className="px-3 py-2 text-right font-medium">P</th>
                  <th className="px-3 py-2 text-right font-medium">R</th>
                  <th className="px-3 py-2 text-right font-medium">F1</th>
                  <th className="px-3 py-2 text-right font-medium">n</th>
                </tr>
              </thead>
              <tbody>
                {report.perClass.map((c) => (
                  <tr key={c.label} className="border-t border-border">
                    <td className="px-3 py-2 font-mono text-xs">{c.label}</td>
                    <td className="tabular px-3 py-2 text-right">{c.precision.toFixed(2)}</td>
                    <td className="tabular px-3 py-2 text-right">{c.recall.toFixed(2)}</td>
                    <td className={clsx('tabular px-3 py-2 text-right font-semibold', c.f1 < target ? 'text-danger' : c.f1 < 0.9 ? 'text-warning' : 'text-success')}>{c.f1.toFixed(2)}</td>
                    <td className="tabular px-3 py-2 text-right text-muted">{c.support}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Card>
        <Card>
          <CardHeader title="Матриця помилок" subtitle="Рядки — справжній клас, стовпці — передбачений" />
          <div className="scrollbar-thin overflow-x-auto p-4">
            <ConfusionMatrix labels={report.labels} matrix={report.confusionMatrix} />
          </div>
        </Card>
      </div>
    </div>
  )
}

function ConfusionMatrix({ labels, matrix }: { labels: string[]; matrix: number[][] }) {
  const max = Math.max(1, ...matrix.flat())
  const short = (l: string) => l.slice(0, 4)
  return (
    <table className="mx-auto border-separate border-spacing-0.5 text-[11px]">
      <thead>
        <tr>
          <th />
          {labels.map((l) => (
            <th key={l} className="h-16 w-7 align-bottom font-medium text-muted" title={l}>
              <div className="mx-auto w-3 origin-bottom-left translate-x-2 -rotate-60 whitespace-nowrap">{short(l)}</div>
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {matrix.map((row, i) => (
          <tr key={labels[i]}>
            <th className="pr-2 text-right font-mono font-medium text-muted" title={labels[i]}>
              {labels[i]}
            </th>
            {row.map((v, j) => {
              const a = v / max
              const diag = i === j
              return (
                <td
                  key={j}
                  title={`${labels[i]} → ${labels[j]}: ${v}`}
                  className="tabular size-7 rounded text-center"
                  style={{
                    background: v === 0 ? 'var(--surface-2)' : diag ? `rgba(16, 163, 127, ${0.15 + a * 0.85})` : `rgba(239, 68, 68, ${0.2 + a * 0.8})`,
                    color: v && (diag ? a > 0.5 : a > 0.4) ? 'white' : 'var(--text-2)',
                  }}
                >
                  {v || ''}
                </td>
              )
            })}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function UsersTab() {
  const me = useUser()
  const qc = useQueryClient()
  const [search, setSearch] = useState('')
  const q = useQuery({
    queryKey: ['admin', 'users', search],
    queryFn: () => api<AdminUser[]>('/api/admin/users', { query: { q: search } }),
    placeholderData: (p) => p,
  })
  const role = useMutation({
    mutationFn: ({ id, role }: { id: string; role: 'USER' | 'ADMIN' }) => api<AdminUser>(`/api/admin/users/${id}/role`, { method: 'PUT', body: { role } }),
    onSuccess: (u) => {
      qc.invalidateQueries({ queryKey: ['admin', 'users'] })
      toast.success(`${u.displayName}: ${u.role === 'ADMIN' ? 'надано права адміністратора' : 'права адміністратора знято'}`)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Card>
      <div className="border-b border-border p-4">
        <div className="relative max-w-sm">
          <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted" />
          <Input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Пошук за email або ім’ям" className="pl-9" />
        </div>
      </div>
      {!q.data ? (
        <div className="space-y-2 p-4">
          {[0, 1, 2].map((i) => (
            <Skeleton key={i} className="h-12" />
          ))}
        </div>
      ) : (
        <div className="scrollbar-thin overflow-x-auto">
          <table className="w-full min-w-[680px] text-sm">
            <thead>
              <tr className="text-left text-xs text-muted">
                <th className="px-4 py-2.5 font-medium">Користувач</th>
                <th className="px-4 py-2.5 font-medium">Статус</th>
                <th className="px-4 py-2.5 font-medium">Валюта</th>
                <th className="px-4 py-2.5 font-medium">Реєстрація</th>
                <th className="px-4 py-2.5 text-right font-medium">Роль</th>
              </tr>
            </thead>
            <tbody>
              {q.data.map((u) => (
                <tr key={u.id} className={clsx('border-t border-border', u.status === 'DELETED' && 'opacity-50')}>
                  <td className="px-4 py-3">
                    <div className="flex items-center gap-3">
                      <Avatar name={u.displayName} size={32} />
                      <div className="min-w-0">
                        <div className="truncate font-medium">{u.displayName}</div>
                        <div className="truncate text-xs text-muted">{u.email}</div>
                      </div>
                    </div>
                  </td>
                  <td className="px-4 py-3">
                    <div className="flex flex-wrap gap-1">
                      {u.status === 'DELETED' ? <Badge tone="danger">видалений</Badge> : u.emailVerified ? <Badge tone="success">активний</Badge> : <Badge tone="warning">email не підтверджено</Badge>}
                      {u.mlConsent && <Badge tone="info">ML-згода</Badge>}
                    </div>
                  </td>
                  <td className="px-4 py-3 text-muted">{u.preferredCurrency}</td>
                  <td className="px-4 py-3 text-muted">{formatDate(u.createdAt, true)}</td>
                  <td className="px-4 py-3 text-right">
                    {u.status === 'DELETED' ? (
                      '—'
                    ) : (
                      <Segmented
                        size="sm"
                        value={u.role}
                        onChange={(r) => r !== u.role && role.mutate({ id: u.id, role: r })}
                        options={[
                          { value: 'USER', label: 'Користувач' },
                          { value: 'ADMIN', label: 'Адмін', icon: u.id === me.id ? <Shield className="size-3" /> : undefined },
                        ]}
                      />
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {q.data.length === 0 && <p className="p-8 text-center text-sm text-muted">Нікого не знайдено</p>}
        </div>
      )}
    </Card>
  )
}

import { useMemo, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import {
  ArrowLeft,
  ArrowRight,
  BarChart3,
  Check,
  CheckCircle2,
  ClipboardCopy,
  Download,
  FileText,
  History,
  Lock,
  LogOut,
  Mail,
  MoreHorizontal,
  Pencil,
  Plus,
  ReceiptText,
  Scale,
  Shield,
  ShieldOff,
  Trash2,
  UserMinus,
  UserPlus,
  Users,
  X,
} from 'lucide-react'
import clsx from 'clsx'
import { api, ApiError, download, errorMessage } from '@/lib/api'
import { useUser } from '@/lib/auth'
import { formatDate, formatDateTime, KIND_LABEL, money, percent, plural, relativeDay, SPLIT_LABEL, timeAgo } from '@/lib/format'
import { qk, useInvalidateFinance } from '@/lib/queries'
import type {
  AuditEntry,
  Balance,
  GroupDetail as GroupDetailDto,
  GroupExpense,
  GroupReport,
  GroupStats,
  Invitation,
  Settlement,
  Transfer,
} from '@/lib/types'
import {
  Avatar,
  AvatarStack,
  Badge,
  Button,
  Card,
  CardHeader,
  ConfirmDialog,
  EmptyState,
  Field,
  Input,
  Modal,
  Skeleton,
  Spinner,
  Tabs,
  Textarea,
} from '@/components/ui'
import { CategoryChip, CategoryIcon } from '@/components/CategoryIcon'
import { DonutChart, MemberBarChart, SimpleBarChart } from '@/components/charts'
import { GroupExpenseModal } from '@/components/GroupExpenseForm'
import { KIND_GRADIENT, KIND_ICON } from './Groups'

type Tab = 'expenses' | 'balances' | 'stats' | 'members' | 'audit'

export default function GroupDetail() {
  const { groupId = '' } = useParams()
  const me = useUser()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const invalidate = useInvalidateFinance()
  const [params, setParams] = useSearchParams()
  const TABS: Tab[] = ['expenses', 'balances', 'stats', 'members', 'audit']
  const tab: Tab = TABS.includes(params.get('tab') as Tab) ? (params.get('tab') as Tab) : 'expenses'
  const setTab = (t: Tab) => setParams(t === 'expenses' ? {} : { tab: t }, { replace: true })
  const [expenseModal, setExpenseModal] = useState<{ expense: GroupExpense | null } | null>(null)
  const [inviteOpen, setInviteOpen] = useState(false)
  const [menuOpen, setMenuOpen] = useState(false)
  const [closeOpen, setCloseOpen] = useState(false)
  const [reportOpen, setReportOpen] = useState(false)
  const [editOpen, setEditOpen] = useState(false)
  const [leaveOpen, setLeaveOpen] = useState(false)

  const detail = useQuery({
    queryKey: [...qk.group(groupId), 'detail'],
    queryFn: () => api<GroupDetailDto>(`/api/groups/${groupId}`),
    retry: (n, e) => !(e instanceof ApiError && (e.status === 404 || e.status === 403)) && n < 2,
  })
  const settlements = useQuery({
    queryKey: [...qk.group(groupId), 'settlements'],
    queryFn: () => api<Settlement[]>(`/api/groups/${groupId}/settlements`),
    enabled: detail.isSuccess,
  })

  const closeGroup = useMutation({
    mutationFn: () => api(`/api/groups/${groupId}/close`, { method: 'POST' }),
    onSuccess: () => {
      invalidate()
      setCloseOpen(false)
      toast.success('Групу завершено', { description: 'Нові витрати більше не додаються; погашення боргів доступні.' })
    },
    onError: (e) => {
      setCloseOpen(false)
      toast.error(errorMessage(e))
    },
  })
  const leave = useMutation({
    mutationFn: () => api(`/api/groups/${groupId}/members/${me.id}`, { method: 'DELETE' }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: qk.groups })
      toast.success('Ви вийшли з групи')
      navigate('/groups')
    },
    onError: (e) => {
      setLeaveOpen(false)
      toast.error(errorMessage(e))
    },
  })

  if (detail.isLoading)
    return (
      <div className="space-y-4">
        <Skeleton className="h-40 rounded-3xl" />
        <Skeleton className="h-10 w-80" />
        <Skeleton className="h-64 rounded-2xl" />
      </div>
    )
  if (detail.isError || !detail.data)
    return (
      <Card>
        <EmptyState
          icon={<Users className="size-6" />}
          title="Групу не знайдено"
          text={errorMessage(detail.error)}
          action={
            <Link to="/groups">
              <Button variant="outline">До списку груп</Button>
            </Link>
          }
        />
      </Card>
    )

  const { group: g, members, canManage, closedByName } = detail.data
  const Icon = KIND_ICON[g.kind]
  const active = g.status === 'ACTIVE'
  const pendingForMe = (settlements.data || []).filter((s) => s.status === 'PENDING' && s.canConfirm).length
  const meMember = members.find((m) => m.userId === me.id)

  return (
    <>
      <Link to="/groups" className="mb-4 inline-flex items-center gap-1.5 text-sm text-muted hover:text-text">
        <ArrowLeft className="size-4" /> Усі групи
      </Link>

      {/* Hero */}
      <div className={clsx('relative mb-6 overflow-hidden rounded-3xl bg-gradient-to-br p-6 text-white shadow-pop sm:p-7', KIND_GRADIENT[g.kind], !active && 'grayscale-[60%]')}>
        <Icon className="absolute -right-6 -top-6 size-44 text-white/15" strokeWidth={1.25} />
        <div className="relative flex flex-col gap-5 lg:flex-row lg:items-end lg:justify-between">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="rounded-full bg-white/20 px-2.5 py-0.5 text-xs font-semibold backdrop-blur">{KIND_LABEL[g.kind]}</span>
              <span className="rounded-full bg-white/20 px-2.5 py-0.5 text-xs font-semibold backdrop-blur">{g.baseCurrency}</span>
              {!active && (
                <span className="inline-flex items-center gap-1 rounded-full bg-black/25 px-2.5 py-0.5 text-xs font-semibold">
                  <Lock className="size-3" /> завершена {closedByName ? `· ${closedByName}` : ''}
                </span>
              )}
            </div>
            <h1 className="mt-3 truncate font-display text-3xl font-extrabold">{g.name}</h1>
            {g.description && <p className="mt-1 max-w-xl text-sm text-white/80">{g.description}</p>}
            <div className="mt-4 flex items-center gap-3">
              <AvatarStack names={members.filter((m) => m.status === 'ACTIVE').map((m) => m.displayName)} size={30} max={6} />
              <span className="text-sm text-white/85">
                {g.memberCount} {plural(g.memberCount, 'учасник', 'учасники', 'учасників')}
              </span>
            </div>
          </div>
          <div className="flex flex-wrap items-end gap-6">
            <div>
              <div className="text-xs text-white/70">Витрачено разом</div>
              <div className="tabular font-display text-2xl font-bold">{money(g.totalSpent, g.baseCurrency)}</div>
            </div>
            <div>
              <div className="text-xs text-white/70">{g.myBalance > 0 ? 'Вам винні' : g.myBalance < 0 ? 'Ви винні' : 'Ваш баланс'}</div>
              <div className="tabular font-display text-2xl font-bold">{money(Math.abs(g.myBalance), g.baseCurrency)}</div>
            </div>
          </div>
        </div>
      </div>

      {/* Actions */}
      <div className="mb-5 flex flex-wrap items-center gap-2">
        {active && (
          <Button icon={<Plus className="size-4" />} onClick={() => setExpenseModal({ expense: null })}>
            Додати витрату
          </Button>
        )}
        {active && canManage && (
          <Button variant="outline" icon={<UserPlus className="size-4" />} onClick={() => setInviteOpen(true)}>
            Запросити
          </Button>
        )}
        <Button variant="outline" icon={<FileText className="size-4" />} onClick={() => setReportOpen(true)}>
          Звіт
        </Button>
        <div className="relative ml-auto">
          <Button variant="ghost" size="icon" onClick={() => setMenuOpen((o) => !o)} aria-label="Більше дій" aria-expanded={menuOpen}>
            <MoreHorizontal className="size-5" />
          </Button>
          {menuOpen && (
            <>
              <div className="fixed inset-0 z-30" onClick={() => setMenuOpen(false)} />
              <div className="animate-pop-in absolute right-0 z-40 mt-1 w-60 overflow-hidden rounded-xl border border-border bg-surface p-1 shadow-pop">
                <MenuItem
                  icon={<Download className="size-4" />}
                  onClick={() => {
                    setMenuOpen(false)
                    download(`/api/export/groups/${groupId}/expenses.csv`).catch((e) => toast.error(errorMessage(e)))
                  }}
                >
                  Витрати групи (CSV)
                </MenuItem>
                <MenuItem
                  icon={<Download className="size-4" />}
                  onClick={() => {
                    setMenuOpen(false)
                    download(`/api/export/groups/${groupId}/report.csv`).catch((e) => toast.error(errorMessage(e)))
                  }}
                >
                  Підсумковий звіт (CSV)
                </MenuItem>
                {canManage && active && (
                  <MenuItem
                    icon={<Pencil className="size-4" />}
                    onClick={() => {
                      setMenuOpen(false)
                      setEditOpen(true)
                    }}
                  >
                    Редагувати групу
                  </MenuItem>
                )}
                {canManage && active && (
                  <MenuItem
                    icon={<Lock className="size-4" />}
                    onClick={() => {
                      setMenuOpen(false)
                      setCloseOpen(true)
                    }}
                  >
                    Завершити групу
                  </MenuItem>
                )}
                {meMember?.status === 'ACTIVE' && (
                  <MenuItem
                    danger
                    icon={<LogOut className="size-4" />}
                    onClick={() => {
                      setMenuOpen(false)
                      setLeaveOpen(true)
                    }}
                  >
                    Вийти з групи
                  </MenuItem>
                )}
              </div>
            </>
          )}
        </div>
      </div>

      <Tabs
        value={tab}
        onChange={setTab}
        tabs={[
          { value: 'expenses', label: 'Витрати', icon: <ReceiptText className="size-4" /> },
          { value: 'balances', label: 'Баланси', icon: <Scale className="size-4" />, count: pendingForMe },
          { value: 'stats', label: 'Статистика', icon: <BarChart3 className="size-4" /> },
          { value: 'members', label: 'Учасники', icon: <Users className="size-4" /> },
          { value: 'audit', label: 'Історія', icon: <History className="size-4" /> },
        ]}
      />

      {tab === 'expenses' && <ExpensesTab groupId={groupId} currency={g.baseCurrency} active={active} onEdit={(e) => setExpenseModal({ expense: e })} />}
      {tab === 'balances' && <BalancesTab groupId={groupId} currency={g.baseCurrency} settlements={settlements.data || []} />}
      {tab === 'stats' && <StatsTab groupId={groupId} />}
      {tab === 'members' && <MembersTab detail={detail.data} onInvite={() => setInviteOpen(true)} />}
      {tab === 'audit' && <AuditTab groupId={groupId} />}

      <GroupExpenseModal
        open={!!expenseModal}
        onClose={() => setExpenseModal(null)}
        groupId={groupId}
        currency={g.baseCurrency}
        members={members}
        expense={expenseModal?.expense}
      />
      <InviteModal open={inviteOpen} onClose={() => setInviteOpen(false)} groupId={groupId} />
      <EditGroupModal open={editOpen} onClose={() => setEditOpen(false)} detail={detail.data} />
      <ReportModal open={reportOpen} onClose={() => setReportOpen(false)} groupId={groupId} />
      <ConfirmDialog
        open={closeOpen}
        onClose={() => setCloseOpen(false)}
        onConfirm={() => closeGroup.mutate()}
        loading={closeGroup.isPending}
        title="Завершити групу?"
        text="Після завершення не можна буде додавати чи змінювати витрати. Погашення боргів і звіт залишаться доступними. Дію не можна скасувати."
        confirmLabel="Завершити"
        danger
      />
      <ConfirmDialog
        open={leaveOpen}
        onClose={() => setLeaveOpen(false)}
        onConfirm={() => leave.mutate()}
        loading={leave.isPending}
        title="Вийти з групи?"
        text="Вийти можна лише з нульовим балансом. Історія ваших витрат у групі збережеться."
        confirmLabel="Вийти"
        danger
      />
    </>
  )
}

function MenuItem({ icon, children, onClick, danger }: { icon: React.ReactNode; children: React.ReactNode; onClick: () => void; danger?: boolean }) {
  return (
    <button
      onClick={onClick}
      className={clsx(
        'flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-sm transition-colors cursor-pointer',
        danger ? 'text-danger hover:bg-danger-soft' : 'hover:bg-surface-2',
      )}
    >
      {icon}
      {children}
    </button>
  )
}

// ------------------------------------------------------------------ Витрати

function ExpensesTab({ groupId, currency, active, onEdit }: { groupId: string; currency: string; active: boolean; onEdit: (e: GroupExpense) => void }) {
  const invalidate = useInvalidateFinance()
  const [expanded, setExpanded] = useState<string | null>(null)
  const [deleting, setDeleting] = useState<GroupExpense | null>(null)
  const q = useQuery({
    queryKey: [...qk.group(groupId), 'expenses'],
    queryFn: () => api<GroupExpense[]>(`/api/groups/${groupId}/expenses`),
  })
  const del = useMutation({
    mutationFn: (e: GroupExpense) => api(`/api/groups/${groupId}/expenses/${e.id}`, { method: 'DELETE', query: { expectedVersion: e.version } }),
    onSuccess: () => {
      invalidate()
      setDeleting(null)
      toast.success('Витрату видалено')
    },
    onError: (e) => {
      setDeleting(null)
      invalidate()
      toast.error(errorMessage(e))
    },
  })

  if (q.isLoading)
    return (
      <Card className="space-y-2 p-4">
        {[0, 1, 2, 3].map((i) => (
          <Skeleton key={i} className="h-14" />
        ))}
      </Card>
    )
  if (!q.data?.length)
    return (
      <Card>
        <EmptyState icon={<ReceiptText className="size-6" />} title="Ще немає спільних витрат" text={active ? 'Додайте першу — і SpendWise порахує, хто кому скільки винен.' : undefined} />
      </Card>
    )

  return (
    <>
      <Card className="divide-y divide-border">
        {q.data.map((e) => {
          const open = expanded === e.id
          return (
            <div key={e.id}>
              <button onClick={() => setExpanded(open ? null : e.id)} className="flex w-full items-center gap-3 px-4 py-3 text-left transition-colors hover:bg-surface-2/60 cursor-pointer" aria-expanded={open}>
                <CategoryIcon icon={e.category?.icon} color={e.category?.color} size={40} />
                <div className="min-w-0 flex-1">
                  <div className="truncate text-sm font-medium">{e.description}</div>
                  <div className="mt-0.5 flex flex-wrap items-center gap-x-2 text-xs text-muted">
                    <span>{relativeDay(e.date)}</span>
                    <span>· платив(-ла) {e.payerName}</span>
                    <span className="hidden sm:inline">· {SPLIT_LABEL[e.splitType].toLowerCase()}</span>
                  </div>
                </div>
                <div className="text-right">
                  <div className="tabular text-[15px] font-semibold">{money(e.amount, e.currency)}</div>
                  {e.myShare !== null && <div className="tabular text-xs text-muted">ваша частка {money(e.myShare, e.currency)}</div>}
                </div>
              </button>
              {open && (
                <div className="animate-fade-in bg-surface-2/50 px-4 pb-4 pt-1">
                  <div className="flex flex-wrap items-center gap-2 py-2 text-xs text-muted">
                    {e.category && <CategoryChip name={e.category.name} color={e.category.color} icon={e.category.icon} />}
                    <Badge>{SPLIT_LABEL[e.splitType]}</Badge>
                    <span>
                      Додав(-ла) {e.createdByName} · {formatDateTime(e.createdAt)}
                    </span>
                  </div>
                  <ul className="grid gap-1.5 sm:grid-cols-2">
                    {e.shares.map((s) => (
                      <li key={s.userId} className="flex items-center gap-2 rounded-xl bg-surface px-3 py-2 text-sm">
                        <Avatar name={s.displayName} size={24} />
                        <span className="min-w-0 flex-1 truncate">{s.displayName}</span>
                        {s.percent !== null && <span className="text-xs text-muted">{+Number(s.percent).toFixed(2)}%</span>}
                        {s.weight !== null && <span className="text-xs text-muted">×{s.weight}</span>}
                        <span className="tabular font-semibold">{money(s.amount, currency)}</span>
                      </li>
                    ))}
                  </ul>
                  {e.canEdit && active && (
                    <div className="mt-3 flex gap-2">
                      <Button size="sm" variant="outline" icon={<Pencil className="size-3.5" />} onClick={() => onEdit(e)}>
                        Редагувати
                      </Button>
                      <Button size="sm" variant="ghost" icon={<Trash2 className="size-3.5" />} className="hover:text-danger" onClick={() => setDeleting(e)}>
                        Видалити
                      </Button>
                    </div>
                  )}
                </div>
              )}
            </div>
          )
        })}
      </Card>
      <ConfirmDialog
        open={!!deleting}
        onClose={() => setDeleting(null)}
        onConfirm={() => deleting && del.mutate(deleting)}
        loading={del.isPending}
        danger
        title="Видалити спільну витрату?"
        text={deleting ? `«${deleting.description}» на ${money(deleting.amount, deleting.currency)}. Баланси всіх учасників буде перераховано.` : ''}
        confirmLabel="Видалити"
      />
    </>
  )
}

// ------------------------------------------------------------------ Баланси

function BalancesTab({ groupId, currency, settlements }: { groupId: string; currency: string; settlements: Settlement[] }) {
  const me = useUser()
  const invalidate = useInvalidateFinance()
  const [payTarget, setPayTarget] = useState<Transfer | null>(null)
  const balances = useQuery({
    queryKey: [...qk.group(groupId), 'balances'],
    queryFn: () => api<Balance[]>(`/api/groups/${groupId}/balances`),
  })
  const transfers = useQuery({
    queryKey: [...qk.group(groupId), 'transfers'],
    queryFn: () => api<Transfer[]>(`/api/groups/${groupId}/settlements/suggested`),
  })
  const act = useMutation({
    mutationFn: ({ id, action }: { id: string; action: 'confirm' | 'reject' | 'cancel' }) =>
      api<Settlement>(`/api/groups/${groupId}/settlements/${id}/${action}`, { method: 'POST' }),
    onSuccess: (_, v) => {
      invalidate()
      toast.success(v.action === 'confirm' ? 'Погашення підтверджено' : v.action === 'reject' ? 'Погашення відхилено' : 'Погашення скасовано')
    },
    onError: (e) => {
      invalidate()
      toast.error(errorMessage(e))
    },
  })

  const maxAbs = Math.max(1, ...(balances.data || []).map((b) => Math.abs(b.balance)))
  const pending = settlements.filter((s) => s.status === 'PENDING')
  const history = settlements.filter((s) => s.status !== 'PENDING')

  return (
    <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
      <div className="space-y-6">
        <Card>
          <CardHeader title="Оптимальні перекази" subtitle="Мінімальна кількість переказів, щоб усі розрахувалися" icon={<ArrowRight className="size-[18px]" />} />
          <div className="p-4">
            {transfers.isLoading ? (
              <Skeleton className="h-24" />
            ) : !transfers.data?.length ? (
              <div className="flex flex-col items-center gap-2 py-8 text-center">
                <CheckCircle2 className="size-10 text-success" />
                <div className="font-semibold">Усі розрахувалися</div>
                <div className="text-sm text-muted">Боргів у групі немає.</div>
              </div>
            ) : (
              <ul className="space-y-2">
                {transfers.data.map((t, i) => {
                  const mine = t.fromUserId === me.id || t.toUserId === me.id
                  return (
                    <li key={i} className={clsx('rounded-2xl border p-3.5', mine ? 'border-primary/40 bg-primary-soft/40' : 'border-border')}>
                      <div className="flex items-center gap-2">
                        <Avatar name={t.fromName} size={32} />
                        <div className="min-w-0 flex-1">
                          <div className="flex flex-wrap items-center gap-1.5 text-sm">
                            <b className="truncate">{t.fromUserId === me.id ? 'Ви' : t.fromName}</b>
                            <ArrowRight className="size-3.5 text-muted" />
                            <b className="truncate">{t.toUserId === me.id ? 'вам' : t.toName}</b>
                          </div>
                          {t.pendingSettlementId && <div className="text-xs text-warning">очікує підтвердження отримувача</div>}
                        </div>
                        <span className="tabular text-[15px] font-bold">{money(t.amount, t.currency)}</span>
                      </div>
                      {mine && !t.pendingSettlementId && (
                        <div className="mt-3 flex justify-end">
                          <Button size="sm" variant={t.fromUserId === me.id ? 'primary' : 'outline'} icon={<Check className="size-3.5" />} onClick={() => setPayTarget(t)}>
                            {t.fromUserId === me.id ? 'Я переказав(-ла)' : 'Мені повернули'}
                          </Button>
                        </div>
                      )}
                    </li>
                  )
                })}
              </ul>
            )}
          </div>
        </Card>

        {pending.length > 0 && (
          <Card className="border-warning/40">
            <CardHeader title="Очікують підтвердження" subtitle="Отримувач має підтвердити, що гроші надійшли" />
            <ul className="space-y-2 p-4">
              {pending.map((s) => (
                <SettlementRow key={s.id} s={s} busy={act.isPending && act.variables?.id === s.id} onAction={(action) => act.mutate({ id: s.id, action })} />
              ))}
            </ul>
          </Card>
        )}
      </div>

      <div className="space-y-6">
        <Card>
          <CardHeader title="Баланси учасників" subtitle="Сплачено мінус частка (з урахуванням погашень)" icon={<Scale className="size-[18px]" />} />
          <div className="p-4">
            {balances.isLoading ? (
              <Skeleton className="h-40" />
            ) : (
              <ul className="space-y-3">
                {balances.data?.map((b) => (
                  <li key={b.userId}>
                    <div className="flex items-center gap-2.5">
                      <Avatar name={b.displayName} size={30} />
                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-1.5 truncate text-sm font-medium">
                          {b.displayName}
                          {b.userId === me.id && <span className="text-muted">(ви)</span>}
                          {b.status === 'LEFT' && <Badge>вийшов(-ла)</Badge>}
                        </div>
                        <div className="text-xs text-muted">
                          сплатив(-ла) {money(b.paid, currency)} · частка {money(b.share, currency)}
                        </div>
                      </div>
                      <span className={clsx('tabular text-sm font-bold', b.balance > 0 ? 'text-success' : b.balance < 0 ? 'text-danger' : 'text-muted')}>
                        {money(b.balance, currency, { signed: true })}
                      </span>
                    </div>
                    <div className="mt-1.5 flex h-1.5 items-center">
                      <div className="flex h-full w-1/2 justify-end">
                        {b.balance < 0 && <div className="h-full rounded-l-full bg-danger" style={{ width: `${(Math.abs(b.balance) / maxAbs) * 100}%` }} />}
                      </div>
                      <div className="h-3 w-px bg-border-strong" />
                      <div className="h-full w-1/2">
                        {b.balance > 0 && <div className="h-full rounded-r-full bg-success" style={{ width: `${(b.balance / maxAbs) * 100}%` }} />}
                      </div>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </Card>

        {history.length > 0 && (
          <Card>
            <CardHeader title="Історія погашень" />
            <ul className="space-y-2 p-4">
              {history.map((s) => (
                <SettlementRow key={s.id} s={s} />
              ))}
            </ul>
          </Card>
        )}
      </div>

      <SettlementModal transfer={payTarget} groupId={groupId} onClose={() => setPayTarget(null)} />
    </div>
  )
}

const SETTLEMENT_STATUS: Record<Settlement['status'], { label: string; tone: 'warning' | 'success' | 'danger' | 'neutral' }> = {
  PENDING: { label: 'очікує', tone: 'warning' },
  CONFIRMED: { label: 'підтверджено', tone: 'success' },
  REJECTED: { label: 'відхилено', tone: 'danger' },
  CANCELLED: { label: 'скасовано', tone: 'neutral' },
}

function SettlementRow({ s, onAction, busy }: { s: Settlement; onAction?: (a: 'confirm' | 'reject' | 'cancel') => void; busy?: boolean }) {
  const st = SETTLEMENT_STATUS[s.status]
  return (
    <li className="rounded-2xl border border-border p-3.5">
      <div className="flex items-center gap-2 text-sm">
        <b className="truncate">{s.debtorName}</b>
        <ArrowRight className="size-3.5 shrink-0 text-muted" />
        <b className="truncate">{s.creditorName}</b>
        <span className="tabular ml-auto font-bold">{money(s.amount, s.currency)}</span>
      </div>
      <div className="mt-1 flex flex-wrap items-center gap-2 text-xs text-muted">
        <Badge tone={st.tone}>{st.label}</Badge>
        <span>{timeAgo(s.createdAt)}</span>
        {s.note && <span className="italic">«{s.note}»</span>}
        {s.resolvedByName && s.status !== 'PENDING' && <span>· {s.resolvedByName}</span>}
      </div>
      {onAction && s.status === 'PENDING' && (s.canConfirm || s.canCancel) && (
        <div className="mt-3 flex flex-wrap justify-end gap-2">
          {s.canConfirm && (
            <>
              <Button size="sm" variant="outline" icon={<X className="size-3.5" />} disabled={busy} onClick={() => onAction('reject')}>
                Не отримав(-ла)
              </Button>
              <Button size="sm" icon={<Check className="size-3.5" />} loading={busy} onClick={() => onAction('confirm')}>
                Підтвердити отримання
              </Button>
            </>
          )}
          {s.canCancel && !s.canConfirm && (
            <Button size="sm" variant="ghost" disabled={busy} onClick={() => onAction('cancel')}>
              Скасувати
            </Button>
          )}
        </div>
      )}
    </li>
  )
}

function SettlementModal({ transfer, groupId, onClose }: { transfer: Transfer | null; groupId: string; onClose: () => void }) {
  const invalidate = useInvalidateFinance()
  const [amount, setAmount] = useState('')
  const [note, setNote] = useState('')
  const [last, setLast] = useState<Transfer | null>(null)
  if (transfer !== last) {
    setLast(transfer)
    setAmount(transfer ? String(transfer.amount) : '')
    setNote('')
  }
  const create = useMutation({
    mutationFn: () =>
      api<Settlement>(`/api/groups/${groupId}/settlements`, {
        method: 'POST',
        body: { debtorId: transfer!.fromUserId, creditorId: transfer!.toUserId, amount: amount.replace(',', '.'), note: note || null },
      }),
    onSuccess: (s) => {
      invalidate()
      onClose()
      toast.success(s.status === 'CONFIRMED' ? 'Погашення зафіксовано' : 'Запит на підтвердження надіслано', {
        description: s.status === 'PENDING' ? `${s.creditorName} отримає сповіщення.` : undefined,
      })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Modal
      open={!!transfer}
      onClose={onClose}
      size="sm"
      title="Зафіксувати погашення"
      description={transfer ? `${transfer.fromName} → ${transfer.toName}` : ''}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button loading={create.isPending} disabled={!(Number(amount.replace(',', '.')) > 0)} onClick={() => create.mutate()}>
            Зафіксувати
          </Button>
        </>
      }
    >
      <div className="space-y-4">
        <Field label={`Сума, ${transfer?.currency}`} hint={transfer ? `Можна частково — до ${money(transfer.amount, transfer.currency)}` : undefined}>
          <Input value={amount} onChange={(e) => setAmount(e.target.value)} inputMode="decimal" className="tabular h-12 text-xl font-semibold" />
        </Field>
        <Field label="Коментар (необов’язково)">
          <Textarea value={note} onChange={(e) => setNote(e.target.value)} rows={2} maxLength={300} placeholder="Напр.: переказ на картку" />
        </Field>
        <p className="text-xs text-muted">Якщо погашення фіксує боржник, отримувач має його підтвердити. Якщо отримувач — воно підтверджується одразу.</p>
      </div>
    </Modal>
  )
}

// ------------------------------------------------------------------ Статистика

function StatsTab({ groupId }: { groupId: string }) {
  const q = useQuery({
    queryKey: [...qk.group(groupId), 'stats'],
    queryFn: () => api<GroupStats>(`/api/groups/${groupId}/stats`),
  })
  const s = q.data
  if (!s) return <Skeleton className="h-80 rounded-2xl" />
  if (!s.expenseCount)
    return (
      <Card>
        <EmptyState icon={<BarChart3 className="size-6" />} title="Статистика з’явиться після перших витрат" />
      </Card>
    )
  const granularity = s.timeline[0]?.period.length === 7 ? 'month' : 'day'
  return (
    <div className="space-y-6">
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <Card className="p-5">
          <div className="text-[13px] text-muted">Усього</div>
          <div className="tabular mt-1.5 font-display text-xl font-bold">{money(s.totalSpent, s.currency)}</div>
        </Card>
        <Card className="p-5">
          <div className="text-[13px] text-muted">Витрат</div>
          <div className="tabular mt-1.5 font-display text-xl font-bold">{s.expenseCount}</div>
        </Card>
        <Card className="p-5">
          <div className="text-[13px] text-muted">Середня витрата</div>
          <div className="tabular mt-1.5 font-display text-xl font-bold">{money(s.averageExpense, s.currency)}</div>
        </Card>
        <Card className="p-5">
          <div className="text-[13px] text-muted">Період</div>
          <div className="mt-1.5 text-sm font-semibold">
            {formatDate(s.firstDate)} — {formatDate(s.lastDate, true)}
          </div>
        </Card>
      </div>
      <div className="grid gap-6 xl:grid-cols-2">
        <Card>
          <CardHeader title="Хто скільки сплатив і яка частка" subtitle="Зелений баланс — вам винні, червоний — ви винні" />
          <div className="px-3 pb-4 pt-3">
            <MemberBarChart data={s.byMember} currency={s.currency} />
            <div className="mt-2 flex justify-center gap-4 text-xs text-muted">
              <span className="flex items-center gap-1.5">
                <span className="size-2 rounded-full bg-primary" /> Сплатив(-ла)
              </span>
              <span className="flex items-center gap-1.5">
                <span className="size-2 rounded-full bg-[#f59e0b]" /> Частка
              </span>
            </div>
          </div>
        </Card>
        <Card>
          <CardHeader title="За категоріями" />
          <div className="grid gap-4 p-5 sm:grid-cols-[200px_1fr] sm:items-center">
            <DonutChart
              items={s.byCategory.map((c) => ({ name: c.name, value: c.amount, color: c.color, icon: c.icon, percentage: c.percentage }))}
              total={s.totalSpent}
              currency={s.currency}
              height={200}
            />
            <ul className="space-y-2">
              {s.byCategory.slice(0, 6).map((c) => (
                <li key={c.name} className="flex items-center gap-2 text-sm">
                  <CategoryIcon icon={c.icon} color={c.color} size={24} className="rounded-lg" />
                  <span className="min-w-0 flex-1 truncate">{c.name}</span>
                  <span className="text-xs text-muted">{percent(c.percentage, 1)}</span>
                  <span className="tabular w-24 text-right font-semibold">{money(c.amount, s.currency, { whole: true })}</span>
                </li>
              ))}
            </ul>
          </div>
        </Card>
      </div>
      <Card>
        <CardHeader title="Динаміка витрат групи" />
        <div className="px-3 pb-4 pt-3">
          <SimpleBarChart data={s.timeline} currency={s.currency} granularity={granularity} />
        </div>
      </Card>
    </div>
  )
}

// ------------------------------------------------------------------ Учасники

function MembersTab({ detail, onInvite }: { detail: GroupDetailDto; onInvite: () => void }) {
  const me = useUser()
  const invalidate = useInvalidateFinance()
  const qc = useQueryClient()
  const groupId = detail.group.id
  const [removing, setRemoving] = useState<{ userId: string; name: string } | null>(null)
  const invites = useQuery({
    queryKey: [...qk.group(groupId), 'invitations'],
    queryFn: () => api<Invitation[]>(`/api/groups/${groupId}/invitations`),
    enabled: detail.canManage,
  })
  const role = useMutation({
    mutationFn: ({ userId, role }: { userId: string; role: 'ADMIN' | 'MEMBER' }) =>
      api(`/api/groups/${groupId}/members/${userId}/role`, { method: 'PUT', body: { role } }),
    onSuccess: () => {
      invalidate()
      toast.success('Роль змінено')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const remove = useMutation({
    mutationFn: (userId: string) => api(`/api/groups/${groupId}/members/${userId}`, { method: 'DELETE' }),
    onSuccess: () => {
      invalidate()
      setRemoving(null)
      toast.success('Учасника видалено')
    },
    onError: (e) => {
      setRemoving(null)
      toast.error(errorMessage(e))
    },
  })
  const revoke = useMutation({
    mutationFn: (id: string) => api(`/api/groups/${groupId}/invitations/${id}`, { method: 'DELETE' }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: [...qk.group(groupId), 'invitations'] })
      toast.success('Запрошення відкликано')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const active = detail.group.status === 'ACTIVE'
  const pendingInvites = (invites.data || []).filter((i) => i.status === 'PENDING')

  return (
    <div className="grid gap-6 xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
      <Card>
        <CardHeader title="Учасники" subtitle={`${detail.group.memberCount} активних`} />
        <ul className="divide-y divide-border p-2">
          {detail.members.map((m) => (
            <li key={m.userId} className={clsx('flex items-center gap-3 px-3 py-3', m.status === 'LEFT' && 'opacity-60')}>
              <Avatar name={m.displayName} size={38} />
              <div className="min-w-0 flex-1">
                <div className="flex flex-wrap items-center gap-1.5 text-sm font-medium">
                  <span className="truncate">{m.displayName}</span>
                  {m.userId === me.id && <span className="text-muted">(ви)</span>}
                  {m.role === 'ADMIN' && (
                    <Badge tone="primary" icon={<Shield className="size-3" />}>
                      адмін
                    </Badge>
                  )}
                  {m.status === 'LEFT' && <Badge>вийшов(-ла)</Badge>}
                </div>
                <div className="truncate text-xs text-muted">{m.email}</div>
              </div>
              <span className={clsx('tabular hidden text-sm font-semibold sm:block', m.balance > 0 ? 'text-success' : m.balance < 0 ? 'text-danger' : 'text-muted')}>
                {money(m.balance, detail.group.baseCurrency, { signed: true })}
              </span>
              {detail.canManage && active && m.status === 'ACTIVE' && m.userId !== me.id && (
                <div className="flex gap-0.5">
                  <Button
                    variant="ghost"
                    size="icon-sm"
                    title={m.role === 'ADMIN' ? 'Зняти права адміністратора' : 'Зробити адміністратором'}
                    aria-label={m.role === 'ADMIN' ? 'Зняти права адміністратора' : 'Зробити адміністратором'}
                    onClick={() => role.mutate({ userId: m.userId, role: m.role === 'ADMIN' ? 'MEMBER' : 'ADMIN' })}
                  >
                    {m.role === 'ADMIN' ? <ShieldOff className="size-4" /> : <Shield className="size-4" />}
                  </Button>
                  <Button
                    variant="ghost"
                    size="icon-sm"
                    className="hover:text-danger"
                    title="Видалити з групи"
                    aria-label="Видалити з групи"
                    onClick={() => setRemoving({ userId: m.userId, name: m.displayName })}
                  >
                    <UserMinus className="size-4" />
                  </Button>
                </div>
              )}
            </li>
          ))}
        </ul>
      </Card>

      {detail.canManage && (
        <Card>
          <CardHeader
            title="Запрошення"
            action={
              active && (
                <Button size="sm" variant="soft" icon={<UserPlus className="size-4" />} onClick={onInvite}>
                  Запросити
                </Button>
              )
            }
          />
          <div className="p-4">
            {invites.isLoading ? (
              <Spinner />
            ) : !invites.data?.length ? (
              <p className="py-6 text-center text-sm text-muted">Запрошень ще не було.</p>
            ) : (
              <ul className="space-y-2">
                {invites.data.map((i) => (
                  <li key={i.id} className="flex items-center gap-3 rounded-xl border border-border px-3 py-2.5">
                    <Mail className="size-4 shrink-0 text-muted" />
                    <div className="min-w-0 flex-1">
                      <div className="truncate text-sm">{i.email}</div>
                      <div className="text-xs text-muted">
                        {i.status === 'PENDING' ? `дійсне до ${formatDate(i.expiresAt)}` : timeAgo(i.createdAt)}
                        {i.registeredUser && ' · має акаунт'}
                      </div>
                    </div>
                    <Badge tone={i.status === 'PENDING' ? 'warning' : i.status === 'ACCEPTED' ? 'success' : 'neutral'}>
                      {{ PENDING: 'очікує', ACCEPTED: 'прийнято', DECLINED: 'відхилено', REVOKED: 'відкликано' }[i.status]}
                    </Badge>
                    {i.status === 'PENDING' && (
                      <Button variant="ghost" size="icon-sm" aria-label="Відкликати" title="Відкликати" onClick={() => revoke.mutate(i.id)}>
                        <X className="size-4" />
                      </Button>
                    )}
                  </li>
                ))}
              </ul>
            )}
            {pendingInvites.length > 0 && <p className="mt-3 text-xs text-muted">Запрошення діють 7 днів.</p>}
          </div>
        </Card>
      )}

      <ConfirmDialog
        open={!!removing}
        onClose={() => setRemoving(null)}
        onConfirm={() => removing && remove.mutate(removing.userId)}
        loading={remove.isPending}
        danger
        title={`Видалити ${removing?.name}?`}
        text="Видалити можна лише учасника з нульовим балансом. Його витрати залишаться в історії групи."
        confirmLabel="Видалити"
      />
    </div>
  )
}

function InviteModal({ open, onClose, groupId }: { open: boolean; onClose: () => void; groupId: string }) {
  const qc = useQueryClient()
  const [email, setEmail] = useState('')
  const [error, setError] = useState<string>()
  const [result, setResult] = useState<Invitation | null>(null)
  const [wasOpen, setWasOpen] = useState(false)
  if (open !== wasOpen) {
    setWasOpen(open)
    if (open) {
      setEmail('')
      setError(undefined)
      setResult(null)
    }
  }
  const invite = useMutation({
    mutationFn: () => api<Invitation>(`/api/groups/${groupId}/invitations`, { method: 'POST', body: { email } }),
    onSuccess: (inv) => {
      qc.invalidateQueries({ queryKey: [...qk.group(groupId), 'invitations'] })
      setResult(inv)
    },
    onError: (e) => setError(e instanceof ApiError ? e.fieldError('email') || e.detail : errorMessage(e)),
  })
  const link = result?.inviteUrl
  return (
    <Modal
      open={open}
      onClose={onClose}
      size="sm"
      title="Запросити до групи"
      description="Учасник отримає лист із посиланням. Якщо в нього вже є акаунт — запрошення з’явиться і в застосунку."
      footer={
        result ? (
          <>
            <Button variant="outline" onClick={() => setResult(null)}>
              Запросити ще
            </Button>
            <Button onClick={onClose}>Готово</Button>
          </>
        ) : (
          <>
            <Button variant="outline" onClick={onClose}>
              Скасувати
            </Button>
            <Button loading={invite.isPending} disabled={!email.includes('@')} onClick={() => invite.mutate()}>
              Надіслати
            </Button>
          </>
        )
      }
    >
      {result ? (
        <div className="space-y-3">
          <div className="flex items-center gap-2 rounded-xl bg-success-soft px-3 py-2.5 text-sm text-success">
            <CheckCircle2 className="size-4" /> Запрошення для {result.email} надіслано
          </div>
          {link && (
            <Field label="Або поділіться посиланням напряму">
              <div className="flex gap-2">
                <Input readOnly value={link} onFocus={(e) => e.target.select()} className="text-xs" />
                <Button
                  variant="outline"
                  size="icon"
                  aria-label="Скопіювати"
                  onClick={() => {
                    navigator.clipboard?.writeText(link).then(
                      () => toast.success('Посилання скопійовано'),
                      () => toast.error('Не вдалося скопіювати'),
                    )
                  }}
                >
                  <ClipboardCopy className="size-4" />
                </Button>
              </div>
            </Field>
          )}
        </div>
      ) : (
        <form
          onSubmit={(e) => {
            e.preventDefault()
            invite.mutate()
          }}
        >
          <Field label="Email учасника" error={error}>
            <Input type="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="friend@example.com" autoFocus invalid={!!error} />
          </Field>
        </form>
      )}
    </Modal>
  )
}

function EditGroupModal({ open, onClose, detail }: { open: boolean; onClose: () => void; detail: GroupDetailDto }) {
  const invalidate = useInvalidateFinance()
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [wasOpen, setWasOpen] = useState(false)
  if (open !== wasOpen) {
    setWasOpen(open)
    if (open) {
      setName(detail.group.name)
      setDescription(detail.group.description || '')
    }
  }
  const save = useMutation({
    mutationFn: () => api(`/api/groups/${detail.group.id}`, { method: 'PUT', body: { name, description } }),
    onSuccess: () => {
      invalidate()
      onClose()
      toast.success('Групу оновлено')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  return (
    <Modal
      open={open}
      onClose={onClose}
      size="sm"
      title="Редагувати групу"
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button loading={save.isPending} disabled={!name.trim()} onClick={() => save.mutate()}>
            Зберегти
          </Button>
        </>
      }
    >
      <div className="space-y-4">
        <Field label="Назва">
          <Input value={name} onChange={(e) => setName(e.target.value)} maxLength={100} />
        </Field>
        <Field label="Опис">
          <Textarea value={description} onChange={(e) => setDescription(e.target.value)} rows={3} maxLength={500} />
        </Field>
      </div>
    </Modal>
  )
}

// ------------------------------------------------------------------ Історія та звіт

const AUDIT_TONE: Record<string, string> = {
  EXPENSE_CREATED: 'bg-success',
  EXPENSE_UPDATED: 'bg-info',
  EXPENSE_DELETED: 'bg-danger',
  SETTLEMENT_CONFIRMED: 'bg-success',
  SETTLEMENT_REJECTED: 'bg-danger',
  GROUP_CLOSED: 'bg-text-2',
}

function AuditTab({ groupId }: { groupId: string }) {
  const q = useQuery({
    queryKey: [...qk.group(groupId), 'audit'],
    queryFn: () => api<AuditEntry[]>(`/api/groups/${groupId}/audit`),
  })
  const [open, setOpen] = useState<string | null>(null)
  if (q.isLoading) return <Skeleton className="h-64 rounded-2xl" />
  if (!q.data?.length)
    return (
      <Card>
        <EmptyState icon={<History className="size-6" />} title="Історія порожня" />
      </Card>
    )
  return (
    <Card className="p-5">
      <ol className="relative space-y-5 border-l border-border pl-6">
        {q.data.map((a) => (
          <li key={a.id} className="relative">
            <span className={clsx('absolute -left-[29px] top-1.5 size-2.5 rounded-full ring-4 ring-surface', AUDIT_TONE[a.action] || 'bg-primary')} />
            <div className="text-sm">
              <b>{a.actorName}</b> <span className="text-text-2">· {a.summary}</span>
            </div>
            <div className="mt-0.5 flex items-center gap-2 text-xs text-muted">
              {formatDateTime(a.createdAt)}
              {a.details && (
                <button className="font-medium text-primary hover:underline cursor-pointer" onClick={() => setOpen(open === a.id ? null : a.id)}>
                  {open === a.id ? 'сховати зміни' : 'що змінилося'}
                </button>
              )}
            </div>
            {open === a.id && a.details && <AuditDetails raw={a.details} />}
          </li>
        ))}
      </ol>
    </Card>
  )
}

function AuditDetails({ raw }: { raw: string }) {
  const parsed = useMemo(() => {
    try {
      return JSON.parse(raw) as Record<string, unknown>
    } catch {
      return null
    }
  }, [raw])
  if (!parsed) return <pre className="mt-2 overflow-x-auto rounded-lg bg-surface-2 p-3 text-xs">{raw}</pre>
  const before = (parsed.before || null) as Record<string, unknown> | null
  const after = (parsed.after || null) as Record<string, unknown> | null
  if (before && after) {
    const keys = [...new Set([...Object.keys(before), ...Object.keys(after)])].filter((k) => JSON.stringify(before[k]) !== JSON.stringify(after[k]))
    return (
      <div className="mt-2 overflow-x-auto rounded-xl bg-surface-2 p-3 text-xs">
        <table className="w-full">
          <tbody>
            {keys.map((k) => (
              <tr key={k}>
                <td className="py-0.5 pr-3 font-medium text-muted">{k}</td>
                <td className="py-0.5 pr-3 text-danger line-through">{fmt(before[k])}</td>
                <td className="py-0.5 text-success">{fmt(after[k])}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    )
  }
  return <pre className="mt-2 overflow-x-auto rounded-xl bg-surface-2 p-3 text-xs">{JSON.stringify(parsed, null, 2)}</pre>
}

function fmt(v: unknown): string {
  if (v === null || v === undefined) return '—'
  if (Array.isArray(v)) return v.map((x) => (typeof x === 'object' && x ? Object.values(x as object).join(': ') : String(x))).join(', ')
  if (typeof v === 'object') return JSON.stringify(v)
  return String(v)
}

function ReportModal({ open, onClose, groupId }: { open: boolean; onClose: () => void; groupId: string }) {
  const q = useQuery({
    queryKey: [...qk.group(groupId), 'report'],
    queryFn: () => api<GroupReport>(`/api/groups/${groupId}/report`),
    enabled: open,
  })
  const r = q.data
  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title="Підсумковий звіт"
      description={r ? `${r.group.name} · ${r.stats.expenseCount} витрат · ${money(r.stats.totalSpent, r.stats.currency)}` : undefined}
      footer={
        <>
          <Button variant="outline" icon={<Download className="size-4" />} onClick={() => download(`/api/export/groups/${groupId}/report.csv`).catch((e) => toast.error(errorMessage(e)))}>
            Завантажити CSV
          </Button>
          <Button onClick={onClose}>Закрити</Button>
        </>
      }
    >
      {!r ? (
        <Skeleton className="h-64" />
      ) : (
        <div className="space-y-5">
          <div className={clsx('flex items-center gap-2 rounded-xl px-4 py-3 text-sm font-medium', r.allSettled ? 'bg-success-soft text-success' : 'bg-warning-soft text-warning')}>
            {r.allSettled ? <CheckCircle2 className="size-4" /> : <Scale className="size-4" />}
            {r.allSettled ? 'Усі учасники повністю розрахувалися.' : `Непогашено: ${money(r.outstanding, r.group.baseCurrency)}`}
          </div>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[480px] text-sm">
              <thead>
                <tr className="text-left text-xs text-muted">
                  <th className="py-2 font-medium">Учасник</th>
                  <th className="py-2 text-right font-medium">Сплатив</th>
                  <th className="py-2 text-right font-medium">Частка</th>
                  <th className="py-2 text-right font-medium">Погашення</th>
                  <th className="py-2 text-right font-medium">Баланс</th>
                </tr>
              </thead>
              <tbody>
                {r.balances.map((b) => (
                  <tr key={b.userId} className="border-t border-border">
                    <td className="py-2.5 font-medium">{b.displayName}</td>
                    <td className="tabular py-2.5 text-right">{money(b.paid, r.group.baseCurrency)}</td>
                    <td className="tabular py-2.5 text-right">{money(b.share, r.group.baseCurrency)}</td>
                    <td className="tabular py-2.5 text-right text-muted">
                      {b.sent ? `−${money(b.sent, r.group.baseCurrency)}` : ''} {b.received ? `+${money(b.received, r.group.baseCurrency)}` : ''}
                    </td>
                    <td className={clsx('tabular py-2.5 text-right font-semibold', b.balance > 0 ? 'text-success' : b.balance < 0 ? 'text-danger' : 'text-muted')}>
                      {money(b.balance, r.group.baseCurrency, { signed: true })}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {r.transfers.length > 0 && (
            <div>
              <h4 className="mb-2 text-sm font-semibold">Перекази для повного розрахунку</h4>
              <ul className="space-y-1.5">
                {r.transfers.map((t, i) => (
                  <li key={i} className="flex items-center gap-2 rounded-xl bg-surface-2 px-3 py-2 text-sm">
                    <b>{t.fromName}</b> <ArrowRight className="size-3.5 text-muted" /> <b>{t.toName}</b>
                    <span className="tabular ml-auto font-semibold">{money(t.amount, t.currency)}</span>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>
      )}
    </Modal>
  )
}

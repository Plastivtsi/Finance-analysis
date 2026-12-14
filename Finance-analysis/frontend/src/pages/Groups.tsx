import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Archive, BellRing, Check, Home, Mail, PartyPopper, Plane, Plus, Shapes, Users, X } from 'lucide-react'
import clsx from 'clsx'
import { api, errorMessage } from '@/lib/api'
import { CURRENCIES, KIND_LABEL, money, plural, timeAgo } from '@/lib/format'
import { qk, useGroups, useInvitations } from '@/lib/queries'
import type { GroupDetail, GroupKind, GroupSummary } from '@/lib/types'
import { AvatarStack, Badge, Button, Card, EmptyState, Field, Input, Modal, PageHeader, Segmented, Select, Skeleton, Textarea } from '@/components/ui'

export const KIND_ICON: Record<GroupKind, typeof Plane> = { TRIP: Plane, EVENT: PartyPopper, HOUSEHOLD: Home, OTHER: Shapes }
export const KIND_GRADIENT: Record<GroupKind, string> = {
  TRIP: 'from-sky-400 to-indigo-500',
  EVENT: 'from-pink-400 to-rose-500',
  HOUSEHOLD: 'from-emerald-400 to-teal-600',
  OTHER: 'from-amber-400 to-orange-500',
}

export default function Groups() {
  const groups = useGroups()
  const invitations = useInvitations()
  const qc = useQueryClient()
  const navigate = useNavigate()
  const [creating, setCreating] = useState(false)
  const [filter, setFilter] = useState<'active' | 'closed'>('active')

  const respond = useMutation({
    mutationFn: ({ id, accept }: { id: string; accept: boolean }) =>
      accept
        ? api<GroupDetail>(`/api/invitations/${id}/accept`, { method: 'POST' })
        : api(`/api/invitations/${id}/decline`, { method: 'POST' }).then(() => null),
    onSuccess: (g) => {
      qc.invalidateQueries({ queryKey: qk.invitations })
      qc.invalidateQueries({ queryKey: qk.groups })
      if (g) {
        toast.success(`Ви приєдналися до «${g.group.name}»`)
        navigate(`/groups/${g.group.id}`)
      } else toast('Запрошення відхилено')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const list = (groups.data || []).filter((g) => (filter === 'active' ? g.status === 'ACTIVE' : g.status === 'CLOSED'))
  const closedCount = (groups.data || []).filter((g) => g.status === 'CLOSED').length
  const totalOwedToMe = (groups.data || []).filter((g) => g.myBalance > 0).reduce((s, g) => s + g.myBalance, 0)
  const totalIOwe = (groups.data || []).filter((g) => g.myBalance < 0).reduce((s, g) => s + g.myBalance, 0)
  const mainCurrency = groups.data?.[0]?.baseCurrency || 'UAH'
  const sameCurrency = (groups.data || []).every((g) => g.baseCurrency === mainCurrency)

  return (
    <>
      <PageHeader
        title="Групи"
        subtitle="Спільні витрати з друзями, родиною чи сусідами"
        actions={
          <Button icon={<Plus className="size-4" />} onClick={() => setCreating(true)}>
            Нова група
          </Button>
        }
      />

      {invitations.data && invitations.data.length > 0 && (
        <Card className="mb-6 overflow-hidden border-primary/30">
          <div className="flex items-center gap-2 bg-primary-soft px-5 py-3 text-sm font-semibold text-primary-soft-fg">
            <BellRing className="size-4" /> Вас запросили до {plural(invitations.data.length, 'групи', 'груп', 'груп')}
          </div>
          <ul className="divide-y divide-border">
            {invitations.data.map((inv) => (
              <li key={inv.id} className="flex flex-col gap-3 px-5 py-4 sm:flex-row sm:items-center">
                <div className="min-w-0 flex-1">
                  <div className="font-semibold">{inv.groupName}</div>
                  <div className="text-[13px] text-muted">
                    {inv.invitedByName} запросив(-ла) {timeAgo(inv.createdAt)}
                  </div>
                </div>
                <div className="flex gap-2">
                  <Button
                    variant="outline"
                    size="sm"
                    icon={<X className="size-4" />}
                    onClick={() => respond.mutate({ id: inv.id, accept: false })}
                    disabled={respond.isPending}
                  >
                    Відхилити
                  </Button>
                  <Button
                    size="sm"
                    icon={<Check className="size-4" />}
                    onClick={() => respond.mutate({ id: inv.id, accept: true })}
                    loading={respond.isPending && respond.variables?.id === inv.id && respond.variables.accept}
                  >
                    Приєднатися
                  </Button>
                </div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      {groups.data && groups.data.length > 0 && sameCurrency && (
        <div className="mb-6 grid grid-cols-2 gap-4">
          <Card className="p-5">
            <div className="text-[13px] font-medium text-muted">Вам винні</div>
            <div className="tabular mt-1.5 font-display text-2xl font-bold text-success">{money(totalOwedToMe, mainCurrency)}</div>
          </Card>
          <Card className="p-5">
            <div className="text-[13px] font-medium text-muted">Ви винні</div>
            <div className="tabular mt-1.5 font-display text-2xl font-bold text-danger">{money(Math.abs(totalIOwe), mainCurrency)}</div>
          </Card>
        </div>
      )}

      {closedCount > 0 && (
        <Segmented
          className="mb-4"
          value={filter}
          onChange={setFilter}
          options={[
            { value: 'active', label: 'Активні', icon: <Users className="size-3.5" /> },
            { value: 'closed', label: `Завершені (${closedCount})`, icon: <Archive className="size-3.5" /> },
          ]}
        />
      )}

      {groups.isLoading ? (
        <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
          {[0, 1, 2].map((i) => (
            <Skeleton key={i} className="h-[200px] rounded-2xl" />
          ))}
        </div>
      ) : list.length === 0 ? (
        <Card>
          <EmptyState
            icon={<Users className="size-6" />}
            title={filter === 'active' ? 'Ще немає активних груп' : 'Немає завершених груп'}
            text="Створіть групу для поїздки, свята чи спільного житла й запросіть учасників за email."
            action={
              filter === 'active' && (
                <Button icon={<Plus className="size-4" />} onClick={() => setCreating(true)}>
                  Створити групу
                </Button>
              )
            }
          />
        </Card>
      ) : (
        <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
          {list.map((g) => (
            <GroupCard key={g.id} g={g} />
          ))}
        </div>
      )}

      <CreateGroupModal open={creating} onClose={() => setCreating(false)} />
    </>
  )
}

function GroupCard({ g }: { g: GroupSummary }) {
  const Icon = KIND_ICON[g.kind] || Shapes
  return (
    <Link to={`/groups/${g.id}`} className="group block">
      <Card className="h-full overflow-hidden transition-all group-hover:-translate-y-0.5 group-hover:shadow-pop">
        <div className={clsx('relative h-20 bg-gradient-to-br', KIND_GRADIENT[g.kind], g.status === 'CLOSED' && 'grayscale')}>
          <Icon className="absolute -bottom-4 right-4 size-20 text-white/20" strokeWidth={1.5} />
          <div className="absolute left-4 top-3 flex gap-1.5">
            <span className="rounded-full bg-white/25 px-2 py-0.5 text-[11px] font-semibold text-white backdrop-blur">{KIND_LABEL[g.kind]}</span>
            {g.myRole === 'ADMIN' && <span className="rounded-full bg-white/25 px-2 py-0.5 text-[11px] font-semibold text-white backdrop-blur">адмін</span>}
          </div>
          {g.pendingForMe > 0 && (
            <span className="absolute right-3 top-3 inline-flex items-center gap-1 rounded-full bg-white px-2 py-0.5 text-[11px] font-bold text-warning shadow">
              <BellRing className="size-3" /> {g.pendingForMe}
            </span>
          )}
        </div>
        <div className="p-5">
          <div className="flex items-start justify-between gap-2">
            <h3 className="truncate text-[17px] font-bold">{g.name}</h3>
            {g.status === 'CLOSED' && <Badge>завершена</Badge>}
          </div>
          <div className="mt-1 text-[13px] text-muted">
            {g.expenseCount} {plural(g.expenseCount, 'витрата', 'витрати', 'витрат')} · {money(g.totalSpent, g.baseCurrency, { whole: true })}
          </div>
          <div className="mt-4 flex items-center justify-between">
            <AvatarStack names={g.memberNames} size={28} />
            <div className="text-right">
              <div className="text-[11px] text-muted">{g.myBalance > 0 ? 'вам винні' : g.myBalance < 0 ? 'ви винні' : 'баланс'}</div>
              <div
                className={clsx(
                  'tabular text-[15px] font-bold',
                  g.myBalance > 0 ? 'text-success' : g.myBalance < 0 ? 'text-danger' : 'text-muted',
                )}
              >
                {g.myBalance === 0 ? '0' : money(Math.abs(g.myBalance), g.baseCurrency)}
              </div>
            </div>
          </div>
        </div>
      </Card>
    </Link>
  )
}

function CreateGroupModal({ open, onClose }: { open: boolean; onClose: () => void }) {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const [form, setForm] = useState({ name: '', description: '', kind: 'TRIP' as GroupKind, baseCurrency: 'UAH' })
  const [emails, setEmails] = useState('')
  const [error, setError] = useState<string>()

  const create = useMutation({
    mutationFn: async () => {
      const g = await api<GroupDetail>('/api/groups', { method: 'POST', body: form })
      const list = emails
        .split(/[\s,;]+/)
        .map((s) => s.trim())
        .filter(Boolean)
      const failed: string[] = []
      for (const email of list) {
        try {
          await api(`/api/groups/${g.group.id}/invitations`, { method: 'POST', body: { email } })
        } catch {
          failed.push(email)
        }
      }
      return { g, sent: list.length - failed.length, failed }
    },
    onSuccess: ({ g, sent, failed }) => {
      qc.invalidateQueries({ queryKey: qk.groups })
      onClose()
      setForm({ name: '', description: '', kind: 'TRIP', baseCurrency: 'UAH' })
      setEmails('')
      toast.success(`Групу «${g.group.name}» створено`, {
        description: sent ? `Надіслано запрошень: ${sent}` : undefined,
      })
      if (failed.length) toast.error(`Не вдалося запросити: ${failed.join(', ')}`)
      navigate(`/groups/${g.group.id}`)
    },
    onError: (e) => setError(errorMessage(e)),
  })

  const kinds: GroupKind[] = ['TRIP', 'EVENT', 'HOUSEHOLD', 'OTHER']
  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Нова група"
      description="Ви станете адміністратором групи."
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button loading={create.isPending} disabled={!form.name.trim()} onClick={() => create.mutate()}>
            Створити
          </Button>
        </>
      }
    >
      <div className="space-y-4">
        <div className="grid grid-cols-4 gap-2">
          {kinds.map((k) => {
            const Icon = KIND_ICON[k]
            return (
              <button
                key={k}
                type="button"
                onClick={() => setForm({ ...form, kind: k })}
                className={clsx(
                  'flex flex-col items-center gap-1.5 rounded-xl border p-3 text-xs font-medium transition-colors cursor-pointer',
                  form.kind === k ? 'border-primary bg-primary-soft text-primary-soft-fg' : 'border-border text-muted hover:bg-surface-2',
                )}
              >
                <Icon className="size-5" />
                {KIND_LABEL[k]}
              </button>
            )
          })}
        </div>
        <Field label="Назва" error={error}>
          <Input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} placeholder="Напр.: Карпати 2026" maxLength={100} autoFocus />
        </Field>
        <Field label="Опис (необов’язково)">
          <Textarea value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} rows={2} maxLength={500} />
        </Field>
        <Field label="Валюта групи" hint="Усі спільні витрати і баланси — у цій валюті">
          <Select value={form.baseCurrency} onChange={(e) => setForm({ ...form, baseCurrency: e.target.value })}>
            {CURRENCIES.map((c) => (
              <option key={c}>{c}</option>
            ))}
          </Select>
        </Field>
        <Field label="Запросити учасників" hint="Email через кому або з нового рядка. Можна і пізніше.">
          <div className="relative">
            <Mail className="pointer-events-none absolute left-3 top-3 size-4 text-muted" />
            <Textarea value={emails} onChange={(e) => setEmails(e.target.value)} rows={2} className="pl-9" placeholder="maria@example.com, olena@example.com" />
          </div>
        </Field>
      </div>
    </Modal>
  )
}

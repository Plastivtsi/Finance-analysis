import { Link, useNavigate, useParams } from 'react-router'
import { useMutation, useQuery } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Clock, Users, XCircle } from 'lucide-react'
import { api, errorMessage } from '@/lib/api'
import { useAuth } from '@/lib/auth'
import { KIND_LABEL } from '@/lib/format'
import type { GroupDetail, InvitationPreview } from '@/lib/types'
import { Avatar, Badge, Button, Spinner } from '@/components/ui'

export default function InviteAccept() {
  const { token = '' } = useParams()
  const { status } = useAuth()
  const navigate = useNavigate()
  const preview = useQuery({
    queryKey: ['invite-preview', token],
    queryFn: () => api<InvitationPreview>(`/api/invitations/preview/${encodeURIComponent(token)}`, { auth: false }),
    retry: false,
  })
  const accept = useMutation({
    mutationFn: () => api<GroupDetail>('/api/invitations/accept', { method: 'POST', body: { token } }),
    onSuccess: (g) => {
      toast.success(`Ви приєдналися до групи «${g.group.name}»`)
      navigate(`/groups/${g.group.id}`)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const next = encodeURIComponent(`/invite/${token}`)

  if (preview.isLoading)
    return (
      <div className="grid place-items-center py-20">
        <Spinner className="size-7" />
      </div>
    )
  if (preview.isError || !preview.data)
    return (
      <div className="animate-pop-in text-center">
        <div className="mx-auto mb-5 grid size-16 place-items-center rounded-3xl bg-danger-soft text-danger">
          <XCircle className="size-8" />
        </div>
        <h2 className="text-2xl font-extrabold">Запрошення недійсне</h2>
        <p className="mt-2 text-sm text-muted">{errorMessage(preview.error)}</p>
        <Link to="/" className="mt-6 inline-block">
          <Button variant="outline">На головну</Button>
        </Link>
      </div>
    )

  const p = preview.data
  const usable = p.status === 'PENDING' && !p.expired
  return (
    <div className="animate-pop-in">
      <div className="rounded-3xl border border-border bg-surface p-6 shadow-card">
        <div className="flex items-center gap-4">
          <div className="grid size-14 place-items-center rounded-2xl bg-primary-soft text-primary">
            <Users className="size-7" />
          </div>
          <div className="min-w-0">
            <div className="text-xs font-medium uppercase tracking-wide text-muted">Запрошення до групи</div>
            <h2 className="truncate text-2xl font-extrabold">{p.groupName}</h2>
          </div>
        </div>
        <div className="mt-5 flex flex-wrap gap-2">
          <Badge tone="primary">{KIND_LABEL[p.groupKind] || p.groupKind}</Badge>
          <Badge>{p.baseCurrency}</Badge>
          <Badge>
            {p.memberCount} учасн{p.memberCount === 1 ? 'ик' : 'иків'}
          </Badge>
        </div>
        <div className="mt-5 flex items-center gap-3 rounded-2xl bg-surface-2 p-3">
          <Avatar name={p.invitedByName} size={36} />
          <div className="text-sm">
            <b>{p.invitedByName}</b> запрошує <span className="text-muted">{p.email}</span>
          </div>
        </div>
        {!usable && (
          <div className="mt-4 flex items-center gap-2 rounded-xl bg-warning-soft px-3 py-2.5 text-sm text-warning">
            <Clock className="size-4" />
            {p.expired ? 'Термін дії запрошення минув.' : 'Запрошення вже використане або скасоване.'}
          </div>
        )}
      </div>
      <div className="mt-6 grid gap-2">
        {status === 'authenticated' ? (
          <>
            <Button size="lg" disabled={!usable} loading={accept.isPending} onClick={() => accept.mutate()}>
              Приєднатися до групи
            </Button>
            <Link to="/groups">
              <Button variant="ghost" className="w-full">
                Не зараз
              </Button>
            </Link>
          </>
        ) : (
          <>
            <Link to={`/login?next=${next}`}>
              <Button size="lg" className="w-full" disabled={!usable}>
                Увійти, щоб приєднатися
              </Button>
            </Link>
            <Link to={`/register?next=${next}`}>
              <Button variant="outline" size="lg" className="w-full" disabled={!usable}>
                Створити акаунт
              </Button>
            </Link>
          </>
        )}
      </div>
    </div>
  )
}

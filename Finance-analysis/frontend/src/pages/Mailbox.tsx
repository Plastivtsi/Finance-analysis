import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, ArrowUpRight, Inbox, Mail, RefreshCw, Search, Trash2 } from 'lucide-react'
import { api } from '@/lib/api'
import { formatDateTime } from '@/lib/format'
import type { MailboxEmail } from '@/lib/types'
import { Button, Card, EmptyState, Input, Skeleton } from '@/components/ui'
import { Logo, ThemeToggle } from '@/components/Layout'

/** Демо-поштова скринька: листи підтвердження, відновлення пароля, запрошень і сповіщень. */
export default function Mailbox() {
  const [params, setParams] = useSearchParams()
  const [filter, setFilter] = useState(params.get('email') || '')
  const email = params.get('email') || ''
  const qc = useQueryClient()
  const q = useQuery({
    queryKey: ['mailbox', email],
    queryFn: () => api<MailboxEmail[]>('/api/dev/mailbox', { query: { email }, auth: false }),
    refetchInterval: 5000,
  })
  const clear = useMutation({
    mutationFn: () => api('/api/dev/mailbox', { method: 'DELETE', auth: false }),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['mailbox'] }),
  })

  const local = (url: string) => {
    try {
      const u = new URL(url)
      return u.pathname + u.search
    } catch {
      return url
    }
  }

  return (
    <div className="min-h-dvh">
      <header className="border-b border-border bg-surface">
        <div className="mx-auto flex h-16 max-w-4xl items-center justify-between px-4">
          <Link to="/">
            <Logo />
          </Link>
          <div className="flex items-center gap-1">
            <Link to="/login">
              <Button variant="ghost" size="sm" icon={<ArrowLeft className="size-4" />}>
                До застосунку
              </Button>
            </Link>
            <ThemeToggle />
          </div>
        </div>
      </header>
      <main className="mx-auto max-w-4xl px-4 py-8">
        <div className="mb-6 flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
          <div>
            <h1 className="flex items-center gap-2 text-2xl font-bold">
              <Inbox className="size-6 text-primary" /> Тестова пошта
            </h1>
            <p className="mt-1 max-w-xl text-sm text-muted">
              Демо-режим: усі листи SpendWise (підтвердження email, відновлення пароля, запрошення до груп, запити на
              підтвердження переказів) потрапляють сюди. Для реальної відправки задайте SMTP_HOST.
            </p>
          </div>
          <div className="flex gap-2">
            <Button variant="outline" size="sm" icon={<RefreshCw className="size-4" />} onClick={() => q.refetch()}>
              Оновити
            </Button>
            <Button variant="ghost" size="sm" icon={<Trash2 className="size-4" />} onClick={() => clear.mutate()} loading={clear.isPending}>
              Очистити
            </Button>
          </div>
        </div>
        <form
          className="mb-5 flex gap-2"
          onSubmit={(e) => {
            e.preventDefault()
            setParams(filter.trim() ? { email: filter.trim() } : {})
          }}
        >
          <div className="relative flex-1">
            <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted" />
            <Input className="pl-9" placeholder="Фільтр за адресою отримувача" value={filter} onChange={(e) => setFilter(e.target.value)} />
          </div>
          <Button type="submit" variant="secondary">
            Показати
          </Button>
        </form>
        {q.isLoading ? (
          <div className="space-y-3">
            {[0, 1, 2].map((i) => (
              <Skeleton key={i} className="h-28" />
            ))}
          </div>
        ) : !q.data?.length ? (
          <Card>
            <EmptyState icon={<Mail className="size-6" />} title="Листів немає" text="Зареєструйтесь або запросіть когось до групи — лист з’явиться тут." />
          </Card>
        ) : (
          <div className="space-y-3">
            {q.data.map((m) => (
              <Card key={m.id} className="p-5">
                <div className="flex flex-col gap-1 sm:flex-row sm:items-start sm:justify-between">
                  <div className="min-w-0">
                    <h3 className="font-semibold">{m.subject}</h3>
                    <div className="text-[13px] text-muted">
                      Кому: <span className="text-text-2">{m.to}</span>
                    </div>
                  </div>
                  <span className="shrink-0 text-xs text-muted">{formatDateTime(m.createdAt)}</span>
                </div>
                <p className="mt-3 whitespace-pre-line text-sm text-text-2">{m.body}</p>
                {m.actionUrl && (
                  <Link to={local(m.actionUrl)} className="mt-4 inline-block">
                    <Button size="sm" icon={<ArrowUpRight className="size-4" />}>
                      {m.actionLabel || 'Відкрити'}
                    </Button>
                  </Link>
                )}
              </Card>
            ))}
          </div>
        )}
      </main>
    </div>
  )
}

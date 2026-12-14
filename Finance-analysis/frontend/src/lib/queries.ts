import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback } from 'react'
import { api } from './api'
import type { Category, ClassificationJob, GroupSummary, Invitation } from './types'

export const qk = {
  categories: ['categories'] as const,
  expenses: ['expenses'] as const,
  groupShares: ['group-shares'] as const,
  dashboard: ['dashboard'] as const,
  analytics: ['analytics'] as const,
  budgets: ['budgets'] as const,
  groups: ['groups'] as const,
  group: (id: string) => ['group', id] as const,
  invitations: ['invitations'] as const,
  me: ['me'] as const,
}

export function useCategories() {
  return useQuery({
    queryKey: qk.categories,
    queryFn: () => api<Category[]>('/api/categories'),
    staleTime: 60_000,
  })
}

export function useGroups() {
  return useQuery({ queryKey: qk.groups, queryFn: () => api<GroupSummary[]>('/api/groups') })
}

export function useInvitations() {
  return useQuery({
    queryKey: qk.invitations,
    queryFn: () => api<Invitation[]>('/api/invitations'),
    refetchInterval: 60_000,
  })
}

/** Інвалідація всього, що залежить від витрат (списки, аналітика, бюджети, групи). */
export function useInvalidateFinance() {
  const qc = useQueryClient()
  return useCallback(() => {
    for (const key of [qk.expenses, qk.groupShares, qk.dashboard, qk.analytics, qk.budgets, qk.groups, qk.categories]) {
      qc.invalidateQueries({ queryKey: key })
    }
    qc.invalidateQueries({ queryKey: ['group'] })
  }, [qc])
}

/** Очікування завершення фонової ML-класифікації (CF-05). */
export async function waitForJob(jobId: string, timeoutMs = 15_000): Promise<ClassificationJob | null> {
  const started = Date.now()
  let delay = 300
  while (Date.now() - started < timeoutMs) {
    const job = await api<ClassificationJob>(`/api/classification-jobs/${jobId}`)
    if (job.status === 'DONE' || job.status === 'FAILED' || job.status === 'SUPERSEDED') return job
    await new Promise((r) => setTimeout(r, delay))
    delay = Math.min(delay * 1.5, 1500)
  }
  return null
}

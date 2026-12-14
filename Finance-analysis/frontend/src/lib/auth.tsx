import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { api, configureSession, hasSessionHint, refreshSession, setAccessToken } from './api'
import type { TokenResponse, User } from './types'

type Status = 'loading' | 'authenticated' | 'anonymous'

interface AuthState {
  status: Status
  user: User | null
  login: (email: string, password: string) => Promise<User>
  logout: () => Promise<void>
  setUser: (u: User) => void
  forget: () => void
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<Status>('loading')
  const [user, setUserState] = useState<User | null>(null)
  const qc = useQueryClient()

  const forget = useCallback(() => {
    setAccessToken(null)
    setUserState(null)
    setStatus('anonymous')
    qc.clear()
  }, [qc])

  useEffect(() => {
    configureSession({
      onExpired: forget,
      onRefreshed: (t) => setUserState(t.user),
    })
    // Відновлення сесії з httpOnly refresh-cookie
    if (!hasSessionHint()) {
      setStatus('anonymous')
      return
    }
    refreshSession().then((t) => {
      if (t) {
        setUserState(t.user)
        setStatus('authenticated')
      } else {
        setStatus('anonymous')
      }
    })
  }, [forget])

  const login = useCallback(async (email: string, password: string) => {
    const t = await api<TokenResponse>('/api/auth/login', { method: 'POST', body: { email, password }, auth: false })
    setAccessToken(t.accessToken)
    qc.clear()
    setUserState(t.user)
    setStatus('authenticated')
    return t.user
  }, [qc])

  const logout = useCallback(async () => {
    try {
      await api('/api/auth/logout', { method: 'POST' })
    } catch {
      /* навіть якщо сервер недоступний — локально виходимо */
    }
    forget()
  }, [forget])

  const value = useMemo<AuthState>(
    () => ({ status, user, login, logout, setUser: setUserState, forget }),
    [status, user, login, logout, forget],
  )
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider')
  return ctx
}

export function useUser(): User {
  const { user } = useAuth()
  if (!user) throw new Error('No user')
  return user
}

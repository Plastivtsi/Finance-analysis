import { lazy, Suspense, type ReactNode } from 'react'
import { Navigate, Route, Routes, useLocation } from 'react-router'
import { useAuth } from './lib/auth'
import { AppLayout } from './components/Layout'
import { Spinner } from './components/ui'
import { AuthLayout } from './pages/auth/AuthLayout'
import Login from './pages/auth/Login'
import Register from './pages/auth/Register'
import { VerifyEmail, ForgotPassword, ResetPassword } from './pages/auth/AccountFlows'
import InviteAccept from './pages/auth/InviteAccept'
import Mailbox from './pages/Mailbox'
import NotFound from './pages/NotFound'

const Dashboard = lazy(() => import('./pages/Dashboard'))
const Expenses = lazy(() => import('./pages/Expenses'))
const Analytics = lazy(() => import('./pages/Analytics'))
const Budgets = lazy(() => import('./pages/Budgets'))
const Categories = lazy(() => import('./pages/Categories'))
const Groups = lazy(() => import('./pages/Groups'))
const GroupDetail = lazy(() => import('./pages/GroupDetail'))
const Profile = lazy(() => import('./pages/Profile'))
const Admin = lazy(() => import('./pages/Admin'))

function FullScreenLoader() {
  return (
    <div className="grid min-h-dvh place-items-center">
      <Spinner className="size-7" />
    </div>
  )
}

function RequireAuth({ children, admin }: { children: ReactNode; admin?: boolean }) {
  const { status, user } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <FullScreenLoader />
  if (status === 'anonymous') {
    const next = location.pathname + location.search
    return <Navigate to={next === '/' ? '/login' : `/login?next=${encodeURIComponent(next)}`} replace />
  }
  if (admin && user?.role !== 'ADMIN') return <Navigate to="/" replace />
  return <>{children}</>
}

function PublicOnly({ children }: { children: ReactNode }) {
  const { status } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <FullScreenLoader />
  if (status === 'authenticated') {
    const next = new URLSearchParams(location.search).get('next')
    return <Navigate to={next && next.startsWith('/') && !next.startsWith('//') ? next : '/'} replace />
  }
  return <>{children}</>
}

function Page({ children }: { children: ReactNode }) {
  return (
    <Suspense
      fallback={
        <div className="grid min-h-[50vh] place-items-center">
          <Spinner className="size-6" />
        </div>
      }
    >
      {children}
    </Suspense>
  )
}

export default function App() {
  return (
    <Routes>
      <Route element={<AuthLayout />}>
        <Route path="/login" element={<PublicOnly><Login /></PublicOnly>} />
        <Route path="/register" element={<PublicOnly><Register /></PublicOnly>} />
        <Route path="/forgot-password" element={<ForgotPassword />} />
        <Route path="/reset-password" element={<ResetPassword />} />
        <Route path="/verify-email" element={<VerifyEmail />} />
        <Route path="/invite/:token" element={<InviteAccept />} />
      </Route>
      <Route path="/mailbox" element={<Mailbox />} />
      <Route
        element={
          <RequireAuth>
            <AppLayout />
          </RequireAuth>
        }
      >
        <Route index element={<Page><Dashboard /></Page>} />
        <Route path="/expenses" element={<Page><Expenses /></Page>} />
        <Route path="/analytics" element={<Page><Analytics /></Page>} />
        <Route path="/budgets" element={<Page><Budgets /></Page>} />
        <Route path="/categories" element={<Page><Categories /></Page>} />
        <Route path="/groups" element={<Page><Groups /></Page>} />
        <Route path="/groups/:groupId" element={<Page><GroupDetail /></Page>} />
        <Route path="/profile" element={<Page><Profile /></Page>} />
        <Route path="/admin" element={<RequireAuth admin><Page><Admin /></Page></RequireAuth>} />
      </Route>
      <Route path="*" element={<NotFound />} />
    </Routes>
  )
}

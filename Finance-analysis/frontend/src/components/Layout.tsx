import { useEffect, useId, useState, type ReactNode } from 'react'
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router'
import clsx from 'clsx'
import {
  BarChart3,
  LayoutDashboard,
  LogOut,
  Menu,
  Moon,
  PiggyBank,
  Plus,
  ReceiptText,
  Shapes,
  ShieldCheck,
  Sun,
  UserRound,
  Users,
  X,
} from 'lucide-react'
import { useAuth } from '@/lib/auth'
import { useGroups, useInvitations } from '@/lib/queries'
import { Avatar, Button } from './ui'
import { ExpenseFormModal } from './ExpenseForm'

export function Logo({ className, light }: { className?: string; light?: boolean }) {
  // Унікальний id градієнта: кілька логотипів на сторінці (один може бути прихованим) не мають конфліктувати
  const gid = `lg${useId().replace(/:/g, '')}`
  return (
    <div className={clsx('flex items-center gap-2.5', className)}>
      <svg viewBox="0 0 64 64" className="size-8 shrink-0" aria-hidden>
        <defs>
          <linearGradient id={gid} x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stopColor="#2dd4bf" />
            <stop offset="1" stopColor="#0b7a6b" />
          </linearGradient>
        </defs>
        <rect width="64" height="64" rx="16" fill={`url(#${gid})`} />
        <path d="M20 38c0 5 5 8 12 8s12-3 12-8-5-7-12-8-11-3-11-7 4-7 11-7 10 2 11 6" fill="none" stroke="#fff" strokeWidth="5" strokeLinecap="round" />
      </svg>
      <span className={clsx('font-display text-lg font-extrabold tracking-tight', light ? 'text-white' : 'text-text')}>
        Spend<span className={light ? 'text-teal-200' : 'text-primary'}>Wise</span>
      </span>
    </div>
  )
}

export function useTheme() {
  const [dark, setDark] = useState(() => document.documentElement.classList.contains('dark'))
  useEffect(() => {
    document.documentElement.classList.toggle('dark', dark)
    localStorage.setItem('sw-theme', dark ? 'dark' : 'light')
  }, [dark])
  return { dark, toggle: () => setDark((d) => !d) }
}

export function ThemeToggle({ className }: { className?: string }) {
  const { dark, toggle } = useTheme()
  return (
    <Button variant="ghost" size="icon-sm" onClick={toggle} className={className} aria-label={dark ? 'Світла тема' : 'Темна тема'} title={dark ? 'Світла тема' : 'Темна тема'}>
      {dark ? <Sun className="size-[18px]" /> : <Moon className="size-[18px]" />}
    </Button>
  )
}

interface NavItem {
  to: string
  label: string
  icon: ReactNode
  badge?: number
  end?: boolean
}

function NavItems({ items, onNavigate }: { items: NavItem[]; onNavigate?: () => void }) {
  return (
    <nav className="space-y-1">
      {items.map((it) => (
        <NavLink
          key={it.to}
          to={it.to}
          end={it.end}
          onClick={onNavigate}
          className={({ isActive }) =>
            clsx(
              'group flex items-center gap-3 rounded-xl px-3 py-2.5 text-sm font-medium transition-colors',
              isActive ? 'bg-primary-soft text-primary-soft-fg' : 'text-text-2 hover:bg-surface-2 hover:text-text',
            )
          }
        >
          <span className="[&>svg]:size-[18px]">{it.icon}</span>
          <span className="flex-1">{it.label}</span>
          {!!it.badge && (
            <span className="grid min-w-5 place-items-center rounded-full bg-danger px-1.5 text-[11px] font-semibold text-white">
              {it.badge}
            </span>
          )}
        </NavLink>
      ))}
    </nav>
  )
}

export function AppLayout() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [mobileOpen, setMobileOpen] = useState(false)
  const [addOpen, setAddOpen] = useState(false)
  const invitations = useInvitations()
  const groups = useGroups()
  const groupBadge =
    (invitations.data?.length ?? 0) + (groups.data?.reduce((s, g) => s + (g.pendingForMe || 0), 0) ?? 0)

  useEffect(() => setMobileOpen(false), [location.pathname])

  const items: NavItem[] = [
    { to: '/', label: 'Огляд', icon: <LayoutDashboard />, end: true },
    { to: '/expenses', label: 'Витрати', icon: <ReceiptText /> },
    { to: '/analytics', label: 'Аналітика', icon: <BarChart3 /> },
    { to: '/budgets', label: 'Бюджети', icon: <PiggyBank /> },
    { to: '/groups', label: 'Групи', icon: <Users />, badge: groupBadge },
    { to: '/categories', label: 'Категорії', icon: <Shapes /> },
  ]
  if (user?.role === 'ADMIN') items.push({ to: '/admin', label: 'Адміністрування', icon: <ShieldCheck /> })

  const doLogout = async () => {
    await logout()
    navigate('/login')
  }

  const sidebar = (
    <div className="flex h-full flex-col">
      <div className="flex items-center justify-between px-5 pb-6 pt-6">
        <Logo />
        <ThemeToggle className="hidden lg:inline-flex" />
      </div>
      <div className="px-3">
        <Button className="mb-5 w-full" icon={<Plus className="size-4" />} onClick={() => setAddOpen(true)}>
          Додати витрату
        </Button>
        <NavItems items={items} onNavigate={() => setMobileOpen(false)} />
      </div>
      <div className="mt-auto border-t border-border p-3">
        <NavLink
          to="/profile"
          className={({ isActive }) =>
            clsx('flex items-center gap-3 rounded-xl p-2 transition-colors', isActive ? 'bg-surface-2' : 'hover:bg-surface-2')
          }
        >
          <Avatar name={user?.displayName || '?'} size={36} />
          <div className="min-w-0 flex-1">
            <div className="truncate text-sm font-semibold">{user?.displayName}</div>
            <div className="truncate text-xs text-muted">{user?.email}</div>
          </div>
          <UserRound className="size-4 text-muted" />
        </NavLink>
        <button
          onClick={doLogout}
          className="mt-1 flex w-full items-center gap-3 rounded-xl px-3 py-2 text-sm text-muted transition-colors hover:bg-surface-2 hover:text-danger cursor-pointer"
        >
          <LogOut className="size-4" /> Вийти
        </button>
      </div>
    </div>
  )

  return (
    <div className="min-h-dvh lg:pl-[264px]">
      {/* Desktop sidebar */}
      <aside className="fixed inset-y-0 left-0 z-30 hidden w-[264px] border-r border-border bg-surface lg:block">{sidebar}</aside>

      {/* Mobile top bar */}
      <header className="sticky top-0 z-30 flex h-14 items-center justify-between border-b border-border bg-surface/90 px-4 backdrop-blur lg:hidden">
        <Button variant="ghost" size="icon-sm" onClick={() => setMobileOpen(true)} aria-label="Меню">
          <Menu className="size-5" />
        </Button>
        <Logo />
        <ThemeToggle />
      </header>

      {mobileOpen && (
        <div className="fixed inset-0 z-40 lg:hidden">
          <div className="animate-fade-in absolute inset-0 bg-black/40" onClick={() => setMobileOpen(false)} />
          <aside className="animate-pop-in absolute inset-y-0 left-0 w-[280px] max-w-[85vw] bg-surface shadow-pop">
            <Button variant="ghost" size="icon-sm" className="absolute right-3 top-6" onClick={() => setMobileOpen(false)} aria-label="Закрити меню">
              <X className="size-4" />
            </Button>
            {sidebar}
          </aside>
        </div>
      )}

      <main className="mx-auto w-full max-w-[1240px] px-4 pb-28 pt-6 sm:px-6 lg:px-8 lg:pb-12 lg:pt-8">
        <Outlet />
      </main>

      {/* Mobile bottom nav */}
      <nav className="fixed inset-x-0 bottom-0 z-30 grid grid-cols-5 border-t border-border bg-surface/95 pb-[env(safe-area-inset-bottom)] backdrop-blur lg:hidden">
        {[items[0], items[1]].map((it) => (
          <MobileTab key={it.to} {...it} />
        ))}
        <button
          onClick={() => setAddOpen(true)}
          className="flex flex-col items-center justify-center cursor-pointer"
          aria-label="Додати витрату"
        >
          <span className="-mt-5 grid size-12 place-items-center rounded-2xl bg-primary text-primary-fg shadow-pop">
            <Plus className="size-6" />
          </span>
        </button>
        {[items[2], items[4]].map((it) => (
          <MobileTab key={it.to} {...it} />
        ))}
      </nav>

      <ExpenseFormModal open={addOpen} onClose={() => setAddOpen(false)} />
    </div>
  )
}

function MobileTab({ to, label, icon, badge, end }: NavItem) {
  return (
    <NavLink
      to={to}
      end={end}
      className={({ isActive }) =>
        clsx('relative flex flex-col items-center gap-0.5 py-2 text-[11px] font-medium', isActive ? 'text-primary' : 'text-muted')
      }
    >
      <span className="[&>svg]:size-5">{icon}</span>
      {label}
      {!!badge && <span className="absolute right-[22%] top-1.5 size-2 rounded-full bg-danger" />}
    </NavLink>
  )
}


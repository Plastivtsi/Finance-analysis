import { Outlet, Link } from 'react-router'
import { BrainCircuit, Mail, PieChart, Users } from 'lucide-react'
import { Logo, ThemeToggle } from '@/components/Layout'

const FEATURES = [
  { icon: BrainCircuit, title: 'AI-категоризація', text: 'Опишіть витрату — модель сама визначить категорію.' },
  { icon: PieChart, title: 'Зрозуміла аналітика', text: 'Динаміка, категорії, бюджети та попередження.' },
  { icon: Users, title: 'Спільні витрати', text: 'Розподіл у групах і мінімум переказів для розрахунку.' },
]

export function AuthLayout() {
  return (
    <div className="grid min-h-dvh lg:grid-cols-[minmax(0,1fr)_minmax(0,1.05fr)]">
      <aside className="brand-gradient relative hidden overflow-hidden p-10 text-white lg:flex lg:flex-col">
        <Logo light />
        <div className="my-auto max-w-md">
          <h1 className="font-display text-4xl font-extrabold leading-[1.1] tracking-tight">
            Гроші люблять облік.
            <br />
            <span className="text-teal-200">А облік — автоматизацію.</span>
          </h1>
          <p className="mt-4 text-[15px] leading-relaxed text-teal-50/80">
            SpendWise записує витрати за секунди, сам розкладає їх по категоріях і допомагає чесно ділити спільні рахунки з
            друзями.
          </p>
          <ul className="mt-10 space-y-5">
            {FEATURES.map((f) => (
              <li key={f.title} className="flex gap-4">
                <span className="grid size-11 shrink-0 place-items-center rounded-2xl bg-white/10 ring-1 ring-white/15 backdrop-blur">
                  <f.icon className="size-5 text-teal-100" />
                </span>
                <div>
                  <div className="font-semibold">{f.title}</div>
                  <div className="text-sm text-teal-50/70">{f.text}</div>
                </div>
              </li>
            ))}
          </ul>
        </div>
        <MockCard />
      </aside>
      <section className="relative flex flex-col">
        <div className="flex items-center justify-between p-5 lg:justify-end">
          <Logo className="lg:hidden" />
          <div className="flex items-center gap-1">
            <Link
              to="/mailbox"
              className="inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-[13px] text-muted transition-colors hover:bg-surface-2 hover:text-text"
            >
              <Mail className="size-4" /> Тестова пошта
            </Link>
            <ThemeToggle />
          </div>
        </div>
        <div className="flex flex-1 items-center justify-center px-5 pb-12">
          <div className="w-full max-w-[420px]">
            <Outlet />
          </div>
        </div>
      </section>
    </div>
  )
}

function MockCard() {
  const bars = [38, 62, 45, 80, 54, 70, 92]
  return (
    <div className="pointer-events-none absolute -bottom-10 -right-10 w-[340px] [@media(max-height:820px)]:hidden rotate-[-6deg] rounded-3xl bg-white/10 p-5 ring-1 ring-white/15 backdrop-blur-md">
      <div className="text-xs text-teal-100/80">Витрати за тиждень</div>
      <div className="mt-1 font-display text-2xl font-bold">8 420 ₴</div>
      <div className="mt-4 flex h-24 items-end gap-2">
        {bars.map((h, i) => (
          <div key={i} className="flex-1 rounded-t-md bg-gradient-to-t from-teal-300/50 to-teal-100/90" style={{ height: `${h}%` }} />
        ))}
      </div>
    </div>
  )
}

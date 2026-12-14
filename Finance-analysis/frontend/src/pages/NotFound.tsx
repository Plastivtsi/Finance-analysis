import { Link } from 'react-router'
import { Compass } from 'lucide-react'
import { Button } from '@/components/ui'

export default function NotFound() {
  return (
    <div className="grid min-h-dvh place-items-center px-6">
      <div className="text-center">
        <div className="mx-auto mb-6 grid size-16 place-items-center rounded-3xl bg-primary-soft text-primary">
          <Compass className="size-8" />
        </div>
        <div className="font-display text-6xl font-extrabold text-primary">404</div>
        <h1 className="mt-2 text-xl font-bold">Сторінку не знайдено</h1>
        <p className="mt-2 text-sm text-muted">Можливо, посилання застаріло або сторінку перенесено.</p>
        <Link to="/" className="mt-6 inline-block">
          <Button>На головну</Button>
        </Link>
      </div>
    </div>
  )
}

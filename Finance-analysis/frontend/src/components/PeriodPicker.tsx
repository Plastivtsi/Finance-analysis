import { useState } from 'react'
import { CalendarRange } from 'lucide-react'
import { addDays, endOfMonth, startOfMonth, todayISO } from '@/lib/format'
import { Input, Select } from './ui'

export type PresetKey = 'month' | 'prev-month' | '30d' | '3m' | '6m' | 'year' | 'custom'

export interface PeriodValue {
  preset: PresetKey
  from: string
  to: string
}

export function presetRange(preset: PresetKey): { from: string; to: string } {
  const now = new Date()
  const today = todayISO()
  switch (preset) {
    case 'prev-month': {
      const d = new Date(now.getFullYear(), now.getMonth() - 1, 1)
      return { from: startOfMonth(d), to: endOfMonth(d) }
    }
    case '30d':
      return { from: addDays(today, -29), to: today }
    case '3m':
      return { from: startOfMonth(new Date(now.getFullYear(), now.getMonth() - 2, 1)), to: today }
    case '6m':
      return { from: startOfMonth(new Date(now.getFullYear(), now.getMonth() - 5, 1)), to: today }
    case 'year':
      return { from: `${now.getFullYear()}-01-01`, to: today }
    default:
      return { from: startOfMonth(now), to: today }
  }
}

export function initialPeriod(preset: PresetKey = 'month'): PeriodValue {
  return { preset, ...presetRange(preset) }
}

const LABELS: Record<PresetKey, string> = {
  month: 'Цей місяць',
  'prev-month': 'Минулий місяць',
  '30d': 'Останні 30 днів',
  '3m': 'Останні 3 місяці',
  '6m': 'Останні 6 місяців',
  year: 'З початку року',
  custom: 'Свій період…',
}

export function PeriodPicker({ value, onChange }: { value: PeriodValue; onChange: (v: PeriodValue) => void }) {
  const [custom, setCustom] = useState(value.preset === 'custom')
  return (
    <div className="flex flex-wrap items-center gap-2">
      <div className="relative">
        <CalendarRange className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted" />
        <Select
          value={value.preset}
          onChange={(e) => {
            const p = e.target.value as PresetKey
            setCustom(p === 'custom')
            if (p === 'custom') onChange({ ...value, preset: 'custom' })
            else onChange({ preset: p, ...presetRange(p) })
          }}
          className="w-auto min-w-[200px] pl-9"
          aria-label="Період"
        >
          {Object.entries(LABELS).map(([k, l]) => (
            <option key={k} value={k}>
              {l}
            </option>
          ))}
        </Select>
      </div>
      {custom && (
        <div className="flex items-center gap-2">
          <Input
            type="date"
            value={value.from}
            max={value.to}
            onChange={(e) => e.target.value && onChange({ ...value, from: e.target.value })}
            className="w-[150px]"
            aria-label="Від"
          />
          <span className="text-muted">—</span>
          <Input
            type="date"
            value={value.to}
            min={value.from}
            onChange={(e) => e.target.value && onChange({ ...value, to: e.target.value })}
            className="w-[150px]"
            aria-label="До"
          />
        </div>
      )}
    </div>
  )
}

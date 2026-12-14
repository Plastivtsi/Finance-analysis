import {
  Baby,
  Bike,
  BookOpen,
  Briefcase,
  Bus,
  Car,
  CircleEllipsis,
  CircleHelp,
  Coffee,
  Dumbbell,
  Fuel,
  Gamepad2,
  Gift,
  GraduationCap,
  HeartPulse,
  Home,
  Laptop,
  Music,
  PartyPopper,
  PawPrint,
  Pill,
  Plane,
  Repeat,
  Shirt,
  ShoppingBag,
  ShoppingBasket,
  Smartphone,
  Sofa,
  Sparkles,
  Utensils,
  Wifi,
  Wrench,
  type LucideIcon,
} from 'lucide-react'
import clsx from 'clsx'

export const ICONS: Record<string, LucideIcon> = {
  'shopping-basket': ShoppingBasket,
  utensils: Utensils,
  bus: Bus,
  home: Home,
  wifi: Wifi,
  'heart-pulse': HeartPulse,
  'party-popper': PartyPopper,
  shirt: Shirt,
  'graduation-cap': GraduationCap,
  plane: Plane,
  repeat: Repeat,
  dumbbell: Dumbbell,
  sofa: Sofa,
  laptop: Laptop,
  gift: Gift,
  sparkles: Sparkles,
  'paw-print': PawPrint,
  'circle-ellipsis': CircleEllipsis,
  'circle-help': CircleHelp,
  coffee: Coffee,
  car: Car,
  fuel: Fuel,
  'shopping-bag': ShoppingBag,
  smartphone: Smartphone,
  'gamepad-2': Gamepad2,
  music: Music,
  'book-open': BookOpen,
  baby: Baby,
  bike: Bike,
  briefcase: Briefcase,
  pill: Pill,
  wrench: Wrench,
}

export const ICON_CHOICES = Object.keys(ICONS).filter((k) => k !== 'circle-help')

export const COLOR_CHOICES = [
  '#22C55E', '#14B8A6', '#06B6D4', '#3B82F6', '#6366F1', '#8B5CF6', '#A855F7', '#D946EF',
  '#EC4899', '#F43F5E', '#EF4444', '#F97316', '#F59E0B', '#84CC16', '#64748B', '#B45309',
]

export function CategoryIcon({
  icon,
  color,
  size = 36,
  className,
}: {
  icon?: string | null
  color?: string | null
  size?: number
  className?: string
}) {
  const Icon = (icon && ICONS[icon]) || CircleHelp
  const c = color || '#94A3B8'
  return (
    <span
      className={clsx('inline-grid shrink-0 place-items-center rounded-xl', className)}
      style={{ width: size, height: size, background: `${c}1f`, color: c }}
      aria-hidden
    >
      <Icon style={{ width: size * 0.5, height: size * 0.5 }} strokeWidth={2} />
    </span>
  )
}

export function CategoryChip({
  name,
  color,
  icon,
  className,
}: {
  name: string
  color?: string | null
  icon?: string | null
  className?: string
}) {
  const Icon = (icon && ICONS[icon]) || CircleHelp
  const c = color || '#94A3B8'
  return (
    <span
      className={clsx('inline-flex max-w-full items-center gap-1.5 rounded-full px-2 py-0.5 text-xs font-medium', className)}
      style={{ background: `${c}1c`, color: c }}
    >
      <Icon className="size-3.5 shrink-0" />
      <span className="truncate">{name}</span>
    </span>
  )
}

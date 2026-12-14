import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { toast } from 'sonner'
import { Lock, Pencil, Plus, Shapes, Sparkles, Trash2 } from 'lucide-react'
import clsx from 'clsx'
import { api, ApiError, errorMessage } from '@/lib/api'
import { plural } from '@/lib/format'
import { useCategories, useInvalidateFinance } from '@/lib/queries'
import type { Category } from '@/lib/types'
import { Badge, Button, Card, EmptyState, Field, Input, Modal, PageHeader, Select, Skeleton } from '@/components/ui'
import { CategoryIcon, COLOR_CHOICES, ICON_CHOICES, ICONS } from '@/components/CategoryIcon'

export default function Categories() {
  const categories = useCategories()
  const [editing, setEditing] = useState<Category | null | 'new'>(null)
  const [deleting, setDeleting] = useState<Category | null>(null)
  const system = categories.data?.filter((c) => c.system) || []
  const custom = categories.data?.filter((c) => !c.system) || []

  return (
    <>
      <PageHeader
        title="Категорії"
        subtitle="Стандартні категорії використовує AI-класифікатор; власні — для вашого особистого обліку"
        actions={
          <Button icon={<Plus className="size-4" />} onClick={() => setEditing('new')}>
            Нова категорія
          </Button>
        }
      />

      <section>
        <h2 className="mb-3 text-sm font-semibold text-muted">Власні категорії</h2>
        {categories.isLoading ? (
          <Skeleton className="h-24 rounded-2xl" />
        ) : custom.length === 0 ? (
          <Card>
            <EmptyState
              className="py-10"
              icon={<Shapes className="size-6" />}
              title="Ще немає власних категорій"
              text="Створіть, наприклад, «Кава» чи «Подарунки дітям» — їх можна обирати поряд зі стандартними."
              action={
                <Button variant="soft" icon={<Plus className="size-4" />} onClick={() => setEditing('new')}>
                  Створити
                </Button>
              }
            />
          </Card>
        ) : (
          <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
            {custom.map((c) => (
              <CategoryCard key={c.id} c={c} onEdit={() => setEditing(c)} onDelete={() => setDeleting(c)} />
            ))}
          </div>
        )}
      </section>

      <section className="mt-8">
        <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold text-muted">
          Стандартні категорії <Badge tone="primary" icon={<Sparkles className="size-3" />}>AI</Badge>
        </h2>
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {categories.isLoading
            ? Array.from({ length: 9 }).map((_, i) => <Skeleton key={i} className="h-[72px] rounded-2xl" />)
            : system.map((c) => <CategoryCard key={c.id} c={c} />)}
        </div>
      </section>

      <CategoryModal
        open={editing !== null}
        category={editing === 'new' ? null : editing}
        onClose={() => setEditing(null)}
      />
      <DeleteCategoryModal category={deleting} onClose={() => setDeleting(null)} all={categories.data || []} />
    </>
  )
}

function CategoryCard({ c, onEdit, onDelete }: { c: Category; onEdit?: () => void; onDelete?: () => void }) {
  return (
    <Card className="group flex items-center gap-3 p-4">
      <CategoryIcon icon={c.icon} color={c.color} size={40} />
      <div className="min-w-0 flex-1">
        <div className="truncate text-sm font-semibold">{c.name}</div>
        <div className="text-xs text-muted">
          {c.usageCount > 0 ? `${c.usageCount} ${plural(c.usageCount, 'витрата', 'витрати', 'витрат')}` : 'Не використовується'}
        </div>
      </div>
      {c.system ? (
        <Lock className="size-4 text-muted/60" aria-label="Системна категорія" />
      ) : (
        <div className="flex gap-0.5 md:opacity-0 md:group-hover:opacity-100">
          <Button variant="ghost" size="icon-sm" onClick={onEdit} aria-label="Редагувати">
            <Pencil className="size-4" />
          </Button>
          <Button variant="ghost" size="icon-sm" onClick={onDelete} aria-label="Видалити" className="hover:text-danger">
            <Trash2 className="size-4" />
          </Button>
        </div>
      )}
    </Card>
  )
}

function CategoryModal({ open, category, onClose }: { open: boolean; category: Category | null; onClose: () => void }) {
  const invalidate = useInvalidateFinance()
  const [name, setName] = useState('')
  const [color, setColor] = useState(COLOR_CHOICES[0])
  const [icon, setIcon] = useState('coffee')
  const [error, setError] = useState<string | undefined>()
  const [key, setKey] = useState('')
  const k = open ? category?.id || 'new' : ''
  if (k !== key) {
    setKey(k)
    setName(category?.name || '')
    setColor(category?.color || COLOR_CHOICES[Math.floor(Math.random() * COLOR_CHOICES.length)])
    setIcon(category?.icon || 'coffee')
    setError(undefined)
  }

  const save = useMutation({
    mutationFn: () =>
      category
        ? api(`/api/categories/${category.id}`, { method: 'PUT', body: { name, color, icon } })
        : api('/api/categories', { method: 'POST', body: { name, color, icon } }),
    onSuccess: () => {
      invalidate()
      onClose()
      toast.success(category ? 'Категорію оновлено' : 'Категорію створено')
    },
    onError: (e) => {
      if (e instanceof ApiError) setError(e.fieldError('name') || e.detail)
      else toast.error(errorMessage(e))
    },
  })

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={category ? 'Редагування категорії' : 'Нова категорія'}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button loading={save.isPending} disabled={!name.trim()} onClick={() => save.mutate()}>
            Зберегти
          </Button>
        </>
      }
    >
      <div className="space-y-5">
        <div className="flex items-center gap-4 rounded-2xl bg-surface-2 p-4">
          <CategoryIcon icon={icon} color={color} size={48} />
          <div className="min-w-0">
            <div className="truncate font-semibold">{name || 'Назва категорії'}</div>
            <div className="text-xs text-muted">Попередній перегляд</div>
          </div>
        </div>
        <Field label="Назва" error={error}>
          <Input value={name} onChange={(e) => setName(e.target.value)} maxLength={60} placeholder="Напр.: Кава" invalid={!!error} />
        </Field>
        <Field label="Колір">
          <div className="flex flex-wrap gap-2">
            {COLOR_CHOICES.map((c) => (
              <button
                key={c}
                type="button"
                onClick={() => setColor(c)}
                className={clsx('size-8 rounded-full transition-transform cursor-pointer', color === c ? 'scale-110 ring-2 ring-offset-2 ring-offset-surface' : 'hover:scale-105')}
                style={{ background: c, ['--tw-ring-color' as string]: c }}
                aria-label={c}
              />
            ))}
          </div>
        </Field>
        <Field label="Іконка">
          <div className="grid grid-cols-8 gap-1.5 sm:grid-cols-10">
            {ICON_CHOICES.map((name) => {
              const Icon = ICONS[name]
              return (
                <button
                  key={name}
                  type="button"
                  onClick={() => setIcon(name)}
                  className={clsx(
                    'grid aspect-square place-items-center rounded-xl border transition-colors cursor-pointer',
                    icon === name ? 'border-transparent' : 'border-border text-muted hover:bg-surface-2 hover:text-text',
                  )}
                  style={icon === name ? { background: `${color}22`, color } : undefined}
                  aria-label={name}
                >
                  <Icon className="size-[18px]" />
                </button>
              )
            })}
          </div>
        </Field>
      </div>
    </Modal>
  )
}

function DeleteCategoryModal({ category, onClose, all }: { category: Category | null; onClose: () => void; all: Category[] }) {
  const invalidate = useInvalidateFinance()
  const [reassign, setReassign] = useState('none')
  const [inUse, setInUse] = useState(false)
  const [last, setLast] = useState<string | null>(null)
  if ((category?.id ?? null) !== last) {
    setLast(category?.id ?? null)
    setInUse((category?.usageCount ?? 0) > 0)
    setReassign('none')
  }
  const del = useMutation({
    mutationFn: () =>
      api(`/api/categories/${category!.id}`, { method: 'DELETE', query: inUse ? { reassignTo: reassign } : undefined }),
    onSuccess: () => {
      invalidate()
      onClose()
      toast.success('Категорію видалено')
    },
    onError: (e) => {
      if (e instanceof ApiError && e.code === 'CATEGORY_IN_USE') setInUse(true)
      else toast.error(errorMessage(e))
    },
  })
  return (
    <Modal
      open={!!category}
      onClose={onClose}
      size="sm"
      title={`Видалити «${category?.name}»?`}
      footer={
        <>
          <Button variant="outline" onClick={onClose}>
            Скасувати
          </Button>
          <Button variant="danger" loading={del.isPending} onClick={() => del.mutate()}>
            Видалити
          </Button>
        </>
      }
    >
      {inUse ? (
        <div className="space-y-3">
          <p className="text-sm text-text-2">
            Категорія використовується у {category?.usageCount} {plural(category?.usageCount ?? 0, 'витраті', 'витратах', 'витратах')}. Що з ними зробити?
          </p>
          <Select value={reassign} onChange={(e) => setReassign(e.target.value)}>
            <option value="none">Залишити без категорії</option>
            {all
              .filter((c) => c.id !== category?.id)
              .map((c) => (
                <option key={c.id} value={c.id}>
                  Перенести в «{c.name}»
                </option>
              ))}
          </Select>
        </div>
      ) : (
        <p className="text-sm text-text-2">Категорія не використовується — її можна безпечно видалити.</p>
      )}
    </Modal>
  )
}

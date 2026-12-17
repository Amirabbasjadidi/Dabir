import { useState } from 'preact/hooks'
import { formatDate } from '../i18n'
import { addDays } from '../jalali'
import { useStore } from '../store'
import { Button, Field, Modal, useT } from '../ui'
import { DatePicker } from './DatePicker'
import type { Category, Draft, Recurrence, Task } from './local'
import { localToday } from './views'

export function TaskEditor({ task, initial, categories, onSave, onDelete, onClose }: {
  task: Task | null; initial: Partial<Draft>; categories: Category[]
  onSave: (d: Draft) => void; onDelete?: () => void; onClose: () => void
}) {
  const t = useT()
  const { lang, calendar } = useStore()
  const today = localToday()
  const [d, setD] = useState<Draft>({
    kind: task?.kind ?? initial.kind ?? 'task', title: task?.title ?? '', notes: task?.notes ?? '', person: task?.person ?? '',
    category_id: task?.category_id ?? null, due_date: task ? task.due_date : initial.due_date ?? null, due_time: task?.due_time ?? null,
    important: task?.important ?? false, persistent: task?.persistent ?? false, recurrence: task?.recurrence ?? null,
    remind: task ? !!task.remind_at : true,
  })
  const [picking, setPicking] = useState(false)
  const [error, setError] = useState('')
  const set = (p: Partial<Draft>) => setD({ ...d, ...p })
  const submit = (e: Event) => {
    e.preventDefault()
    if (!d.title.trim()) { setError(t('titleRequired')); return }
    onSave(d)
  }
  const freq = d.recurrence?.freq ?? ''
  return (
    <Modal title={t(task ? 'editTask' : 'newTask')} onClose={onClose}>
      <form class="editor" onSubmit={submit}>
        <div class="segmented" role="radiogroup" aria-label={t('kindTask')}>
          {(['task', 'followup', 'idea'] as const).map((k) => (
            <button type="button" role="radio" aria-checked={d.kind === k} class={d.kind === k ? 'on' : ''} onClick={() => set({ kind: k })}>
              {t(k === 'task' ? 'kindTask' : k === 'followup' ? 'kindFollowup' : 'kindIdea')}
            </button>
          ))}
        </div>
        <Field label={t('title')} error={error}>
          <input value={d.title} onInput={(e) => { set({ title: e.currentTarget.value }); setError('') }} autoFocus required maxLength={200} />
        </Field>
        {d.kind === 'followup' && (
          <Field label={t('person')}><input value={d.person} onInput={(e) => set({ person: e.currentTarget.value })} maxLength={64} /></Field>
        )}
        {d.kind !== 'idea' && (
          <>
            <div class="row-wrap">
              <button type="button" class="pill" aria-expanded={picking} onClick={() => setPicking(!picking)}>
                {t('date')}: {d.due_date ? formatDate(d.due_date, lang, calendar, true) : t('noDate')}
              </button>
              {[today, addDays(today, 1)].map((iso, i) => (
                <button type="button" class={`pill${d.due_date === iso ? ' on' : ''}`} onClick={() => set({ due_date: iso })}>{t(i ? 'tomorrow' : 'today')}</button>
              ))}
              {d.due_date && <button type="button" class="pill" onClick={() => set({ due_date: null, due_time: null })}>{t('clear')}</button>}
            </div>
            {picking && <DatePicker value={d.due_date} today={today} lang={lang} cal={calendar} onPick={(iso) => { set({ due_date: iso }); setPicking(false) }} />}
            {d.due_date && (
              <Field label={t('time')}>
                <input type="time" dir="ltr" value={d.due_time ?? ''} onInput={(e) => set({ due_time: e.currentTarget.value || null })} />
              </Field>
            )}
            {d.due_date && d.due_time && (
              <>
                <label class="check"><input type="checkbox" checked={d.remind} onChange={(e) => set({ remind: e.currentTarget.checked })} />{t('remindMe')}</label>
                {d.remind && <label class="check"><input type="checkbox" checked={d.persistent} onChange={(e) => set({ persistent: e.currentTarget.checked })} />{t('persistent')}</label>}
              </>
            )}
            <Field label={t('repeat')}>
              <select value={freq} onChange={(e) => {
                const v = e.currentTarget.value as Recurrence['freq'] | ''
                set({ recurrence: v ? { freq: v, interval: 1 } : null, due_date: v && !d.due_date ? today : d.due_date })
              }}>
                <option value="">{t('repeatNone')}</option>
                <option value="daily">{t('repeatDaily')}</option>
                <option value="weekly">{t('repeatWeekly')}</option>
                <option value="monthly">{t('repeatMonthly')}</option>
                <option value="yearly">{t('repeatYearly')}</option>
              </select>
            </Field>
          </>
        )}
        <label class="check"><input type="checkbox" checked={d.important} onChange={(e) => set({ important: e.currentTarget.checked })} />{t('important')}</label>
        {categories.length > 0 && (
          <Field label={t('category')}>
            <select value={d.category_id ?? ''} onChange={(e) => set({ category_id: e.currentTarget.value || null })}>
              <option value="">{t('noCategory')}</option>
              {categories.map((c) => <option value={c.id}>{c.name}</option>)}
            </select>
          </Field>
        )}
        <Field label={t('notes')}><textarea rows={3} value={d.notes} onInput={(e) => set({ notes: e.currentTarget.value })} /></Field>
        <div class="actions">
          {onDelete && <Button type="button" variant="danger" onClick={onDelete}>{t('delete')}</Button>}
          <span class="spacer" />
          <Button type="button" onClick={onClose}>{t('cancel')}</Button>
          <Button variant="primary" type="submit">{t('save')}</Button>
        </div>
      </form>
    </Modal>
  )
}

import { addDays } from '../jalali'
import type { Task } from './local'

export const VIEWS = ['today', 'tomorrow', 'overdue', 'upcoming', 'someday', 'followups', 'ideas', 'done'] as const
export type View = (typeof VIEWS)[number]

/** Today's date where the browser is (the user's local date). */
export function localToday(d = new Date()): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

const order = (a: Task, b: Task) =>
  (a.due_date ?? '9999').localeCompare(b.due_date ?? '9999') || (a.due_time ?? '99').localeCompare(b.due_time ?? '99') ||
  Number(b.important) - Number(a.important) || a.created_at.localeCompare(b.created_at)

/** The views, computed in the browser from the local copy (the same rules as the Android app). */
export function filterView(tasks: Task[], view: View, today = localToday()): Task[] {
  const tm = addDays(today, 1)
  const open = tasks.filter((t) => !t.done_at && !t.deleted_at)
  const dated = open.filter((t) => t.kind !== 'idea')
  const pick = {
    today: () => dated.filter((t) => t.due_date === today),
    tomorrow: () => dated.filter((t) => t.due_date === tm),
    overdue: () => dated.filter((t) => t.due_date !== null && t.due_date < today),
    upcoming: () => dated.filter((t) => t.due_date !== null && t.due_date > today),
    someday: () => dated.filter((t) => t.due_date === null && t.kind === 'task'),
    followups: () => open.filter((t) => t.kind === 'followup'),
    ideas: () => open.filter((t) => t.kind === 'idea'),
    done: () => tasks.filter((t) => t.done_at && !t.deleted_at).sort((a, b) => b.done_at!.localeCompare(a.done_at!)).slice(0, 100),
  }[view]()
  return view === 'done' ? pick : pick.sort(order)
}

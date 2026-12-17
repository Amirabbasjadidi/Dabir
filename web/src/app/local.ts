// The browser's copy of the user's tasks: works offline, every edit goes to an outbox that /api/sync sends
// (docs/SYNC.md, same protocol as the Android app). Kept in localStorage per user.
import { useEffect, useState } from 'preact/hooks'
import { api, ApiError } from '../api'

export interface Recurrence { freq: 'daily' | 'weekly' | 'monthly' | 'yearly'; interval?: number; byweekday?: number[] }
export interface Task {
  id: string; kind: 'task' | 'followup' | 'idea'; title: string; notes: string; person: string; category_id: string | null
  due_date: string | null; due_time: string | null; remind_at: string | null; important: boolean; persistent: boolean
  recurrence: Recurrence | null; done_at: string | null; created_at: string; updated_at: string; deleted_at: string | null; rev: number
}
export interface Category { id: string; name: string; color: string; position: number; updated_at: string; deleted_at: string | null; rev: number }
interface Change { change_id: string; entity: 'task' | 'category'; id: string; op: 'upsert' | 'delete'; fields: Record<string, unknown>; base_rev: number | null; updated_at: string }
interface Data { cursor: number; tasks: Record<string, Task>; categories: Record<string, Category>; outbox: Change[]; lastSync: number }
export type SyncStatus = 'idle' | 'syncing' | 'offline'

const FIELDS = ['kind', 'title', 'notes', 'person', 'category_id', 'due_date', 'due_time', 'remind_at', 'important', 'persistent', 'recurrence', 'done_at'] as const
export type Draft = Pick<Task, 'kind' | 'title' | 'notes' | 'person' | 'category_id' | 'due_date' | 'due_time' | 'important' | 'persistent' | 'recurrence'> & { remind: boolean }

let key = ''
let data: Data = empty()
let status: SyncStatus = 'idle'
const listeners = new Set<() => void>()

function empty(): Data { return { cursor: 0, tasks: {}, categories: {}, outbox: [], lastSync: 0 } }
function save() { if (key) localStorage.setItem(key, JSON.stringify(data)); listeners.forEach((l) => l()) }
export const stamp = (d = new Date()) => d.toISOString().slice(0, 19) + 'Z'
const uuid = () => crypto.randomUUID()

/** Opens the copy for a user (or none). Another user's copy is never shown. */
export function openStore(userId: number | null) {
  key = userId ? `dabir.local.${userId}` : ''
  data = empty()
  if (key) { try { data = { ...empty(), ...JSON.parse(localStorage.getItem(key) || '{}') } } catch { /* start fresh */ } }
  listeners.forEach((l) => l())
}

/** Removes every local copy (sign-out on a shared browser). */
export function wipeAll() {
  Object.keys(localStorage).filter((k) => k.startsWith('dabir.local.')).forEach((k) => localStorage.removeItem(k))
  openStore(null)
}

export function snapshot() { return { tasks: Object.values(data.tasks), categories: Object.values(data.categories), pending: data.outbox.length, status, lastSync: data.lastSync } }

export function useLocal() {
  const [, force] = useState(0)
  useEffect(() => { const l = () => force((n) => n + 1); listeners.add(l); return () => { listeners.delete(l) } }, [])
  return snapshot()
}

/** Local date + time → UTC stamp, in this browser's time zone. */
export function remindAtFor(date: string | null, time: string | null): string | null {
  return date && time ? stamp(new Date(`${date}T${time}:00`)) : null
}

function put(before: Task | null, after: Task, op: 'upsert' | 'delete' = 'upsert', extra: Record<string, unknown> = {}) {
  data.tasks[after.id] = after
  const fields: Record<string, unknown> = {}
  for (const f of FIELDS) if (!before || op === 'delete' || JSON.stringify(before[f]) !== JSON.stringify(after[f])) fields[f] = after[f]
  data.outbox.push({ change_id: uuid(), entity: 'task', id: after.id, op, fields: { ...fields, ...extra }, base_rev: before?.rev || null, updated_at: after.updated_at })
  save()
  syncSoon()
}

const fromDraft = (d: Draft) => ({
  kind: d.kind, title: d.title.trim(), notes: d.notes, person: d.person, category_id: d.category_id, due_date: d.due_date,
  due_time: d.due_time, remind_at: d.remind ? remindAtFor(d.due_date, d.due_time) : null, important: d.important,
  persistent: d.persistent, recurrence: d.recurrence,
})

export type Undo = { restore: Task[]; created: string[] }

export function addTask(d: Draft): Task {
  const now = stamp()
  const t: Task = { id: uuid(), ...fromDraft(d), done_at: null, created_at: now, updated_at: now, deleted_at: null, rev: 0 }
  put(null, t)
  return t
}

export function editTask(id: string, d: Draft): Undo | null {
  const before = data.tasks[id]
  if (!before) return null
  put(before, { ...before, ...fromDraft(d), updated_at: stamp() })
  return { restore: [before], created: [] }
}

/** Ticks or unticks. A recurring task's next occurrence is made by the server (it arrives with the sync). */
export function setDone(id: string, done: boolean): Undo | null {
  const before = data.tasks[id]
  if (!before || !!before.done_at === done) return null
  const now = stamp()
  put(before, { ...before, done_at: done ? now : null, updated_at: now })
  return { restore: [before], created: [] }
}

export function removeTask(id: string): Undo | null {
  const before = data.tasks[id]
  if (!before) return null
  const now = stamp()
  put(before, { ...before, deleted_at: now, updated_at: now }, 'delete')
  return { restore: [before], created: [] }
}

export function undoLocal(u: Undo) {
  u.created.forEach(removeTask)
  for (const old of u.restore) {
    const cur = data.tasks[old.id]
    if (!cur) continue
    if (cur.deleted_at) addTask({ ...old, remind: !!old.remind_at }) // deletes win on the server: restore as a new task
    else put(cur, { ...old, updated_at: stamp(), rev: cur.rev })
  }
}

/** Rows from the server. Rows with changes still waiting keep their local state. */
export function applyServer(tasks: Task[], categories: Category[]) {
  const pending = new Set(data.outbox.map((c) => c.id))
  for (const t of tasks) {
    const local = data.tasks[t.id]
    data.tasks[t.id] = pending.has(t.id) && local ? { ...local, rev: Math.max(local.rev, t.rev) } : t
  }
  for (const c of categories) data.categories[c.id] = c
  save()
}

let running: Promise<boolean> | null = null
let timer: ReturnType<typeof setTimeout> | undefined

/** Sends the outbox and pulls changes. Resolves true when everything was sent. */
export function sync(): Promise<boolean> {
  if (!key) return Promise.resolve(true)
  if (running) return running.then(() => sync())
  status = 'syncing'
  running = (async () => {
    try {
      let more = true
      while (more) {
        const changes = data.outbox.slice(0, 500)
        const r = await api<{ cursor: number; results: { change_id: string }[]; tasks: Task[]; categories: Category[] }>('/api/sync', {
          body: { cursor: data.cursor, changes },
        })
        const acked = new Set(r.results.map((x) => x.change_id))
        data.outbox = data.outbox.filter((c) => !acked.has(c.change_id))
        applyServer(r.tasks, r.categories)
        data.cursor = r.cursor
        more = changes.length === 500
      }
      data.lastSync = Date.now()
      status = 'idle'
      return true
    } catch (e) {
      status = e instanceof ApiError && e.status === 0 ? 'offline' : 'idle'
      return false
    } finally {
      running = null
      save()
    }
  })()
  return running
}

export function syncSoon(delay = 300) {
  clearTimeout(timer)
  timer = setTimeout(sync, delay)
}

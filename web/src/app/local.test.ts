import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { setState } from '../store'
import { addTask, applyServer, editTask, openStore, removeTask, setDone, snapshot, sync, undoLocal, type Draft, type Task } from './local'
import { filterView } from './views'

const draft = (p: Partial<Draft> = {}): Draft => ({ kind: 'task', title: 'Call Kian', notes: '', person: '', category_id: null, due_date: null,
  due_time: null, important: false, persistent: false, recurrence: null, remind: true, ...p })

let sent: any[] = []
function fakeServer(rows: (body: any) => Task[] = () => []) {
  vi.stubGlobal('fetch', vi.fn(async (_url: string, init: RequestInit) => {
    const body = JSON.parse(String(init.body))
    sent.push(body)
    return new Response(JSON.stringify({ cursor: 7, results: body.changes.map((c: any) => ({ change_id: c.change_id, status: 'applied' })), tasks: rows(body), categories: [] }),
      { status: 200, headers: { 'Content-Type': 'application/json' } })
  }))
}

beforeEach(() => { localStorage.clear(); sent = []; setState({ token: 't' }); openStore(1) })
afterEach(() => vi.unstubAllGlobals())

describe('local store', () => {
  it('queues only changed fields and acknowledges after sync', async () => {
    const t = addTask(draft({ due_date: '2026-12-18', due_time: '10:00' }))
    expect(t.remind_at).toMatch(/Z$/)
    editTask(t.id, draft({ title: 'Call Kian back', due_date: '2026-12-18', due_time: '10:00' }))
    fakeServer()
    expect(await sync()).toBe(true)
    const [first, second] = sent[0].changes
    expect(first.base_rev).toBeNull()
    expect(Object.keys(second.fields)).toEqual(['title'])
    expect(snapshot().pending).toBe(0)
  })

  it('keeps local edits that are still waiting when the server sends an older row', async () => {
    const t = addTask(draft())
    applyServer([{ ...t, title: 'Server title', rev: 5 }], [])
    expect(snapshot().tasks[0].title).toBe('Call Kian')
    expect(snapshot().tasks[0].rev).toBe(5)
  })

  it('stays queued while offline', async () => {
    addTask(draft())
    vi.stubGlobal('fetch', vi.fn(async () => { throw new TypeError('offline') }))
    expect(await sync()).toBe(false)
    expect(snapshot().status).toBe('offline')
    expect(snapshot().pending).toBe(1)
  })

  it('undo restores a ticked and a deleted task', () => {
    const t = addTask(draft())
    undoLocal(setDone(t.id, true)!)
    expect(snapshot().tasks.find((x) => x.id === t.id)!.done_at).toBeNull()
    undoLocal(removeTask(t.id)!)
    const alive = snapshot().tasks.filter((x) => !x.deleted_at)
    expect(alive.map((x) => x.title)).toEqual(['Call Kian']) // restored as a new task: deletes win on the server
  })

  it('each user has their own copy', () => {
    addTask(draft())
    openStore(2)
    expect(snapshot().tasks).toEqual([])
    openStore(1)
    expect(snapshot().tasks).toHaveLength(1)
  })
})

describe('views', () => {
  const mk = (p: Partial<Task>): Task => ({ id: Math.random().toString(), kind: 'task', title: 'x', notes: '', person: '', category_id: null, due_date: null,
    due_time: null, remind_at: null, important: false, persistent: false, recurrence: null, done_at: null, created_at: '2026-01-01T00:00:00Z',
    updated_at: '2026-01-01T00:00:00Z', deleted_at: null, rev: 0, ...p })
  const tasks = [mk({ title: 'today late', due_date: '2026-12-17', due_time: '18:00' }), mk({ title: 'today early', due_date: '2026-12-17', due_time: '08:00' }),
    mk({ title: 'late', due_date: '2026-12-10' }), mk({ title: 'tomorrow', due_date: '2026-12-18' }), mk({ title: 'someday' }),
    mk({ title: 'idea', kind: 'idea' }), mk({ title: 'promise', kind: 'followup', due_date: '2026-12-20' }), mk({ title: 'gone', deleted_at: 'x' }),
    mk({ title: 'done', done_at: '2026-12-17T10:00:00Z', due_date: '2026-12-17' })]
  const titles = (v: Parameters<typeof filterView>[1]) => filterView(tasks, v, '2026-12-17').map((t) => t.title)
  it('splits tasks into views', () => {
    expect(titles('today')).toEqual(['today early', 'today late'])
    expect(titles('overdue')).toEqual(['late'])
    expect(titles('tomorrow')).toEqual(['tomorrow'])
    expect(titles('upcoming')).toEqual(['tomorrow', 'promise'])
    expect(titles('someday')).toEqual(['someday'])
    expect(titles('ideas')).toEqual(['idea'])
    expect(titles('followups')).toEqual(['promise'])
    expect(titles('done')).toEqual(['done'])
  })
})

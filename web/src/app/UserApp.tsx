import { Bell, ChartColumn, CloudOff, MessagesSquare, Plus, RefreshCw, Repeat, Settings, Shield, Star, Sunset } from 'lucide-preact'
import { useEffect, useState } from 'preact/hooks'
import { digits, formatDate } from '../i18n'
import { addDays } from '../jalali'
import { navigate, usePath } from '../router'
import { useStore } from '../store'
import { toast, useT } from '../ui'
import { BriefCard, WeeklyReport } from './Briefs'
import { CommandBar } from './CommandBar'
import { ThinkPage } from './Think'
import { addTask, editTask, openStore, removeTask, setDone, sync, syncSoon, undoLocal, useLocal, type Task, type Undo } from './local'
import { SettingsPage } from './SettingsPage'
import { TaskEditor } from './TaskEditor'
import { filterView, localToday, VIEWS, type View } from './views'

const LABEL: Record<View, Parameters<ReturnType<typeof useT>>[0]> = {
  today: 'today', tomorrow: 'tomorrow', overdue: 'overdue', upcoming: 'upcoming', someday: 'someday', followups: 'followups', ideas: 'ideas', done: 'doneList',
}

export const speakPref = () => localStorage.getItem('dabir.speak') !== '0'

export function UserApp() {
  const { user } = useStore()
  const path = usePath()
  useEffect(() => {
    openStore(user!.id)
    sync()
    const again = () => syncSoon(0)
    const id = setInterval(again, 60000)
    addEventListener('online', again)
    document.addEventListener('visibilitychange', again)
    return () => { clearInterval(id); removeEventListener('online', again); document.removeEventListener('visibilitychange', again) }
  }, [user!.id])
  return path === '/settings' ? <SettingsPage /> : path === '/think' ? <ThinkPage /> : <Home />
}

function SyncBadge() {
  const t = useT()
  const { lang } = useStore()
  const { pending, status } = useLocal()
  if (status === 'syncing') return <span class="icon-btn" role="status" aria-label={t('loading')}><RefreshCw size={18} class="spin" aria-hidden="true" /></span>
  if (status !== 'offline' && !pending) return null
  const label = pending ? t('syncPending', { n: digits(pending, lang) }) : t('offline')
  return <button class="icon-btn muted" aria-label={label} title={label} onClick={() => sync()}><CloudOff size={20} aria-hidden="true" /></button>
}

function Home() {
  const t = useT()
  const { user, lang, calendar } = useStore()
  const { tasks, categories } = useLocal()
  const [view, setView] = useState<View>('today')
  const [editing, setEditing] = useState<Task | 'new' | null>(null)
  // A notification opens /?brief=morning|evening; the top bar opens the evening review and the weekly report.
  const [brief, setBrief] = useState<'morning' | 'evening' | null>(() => {
    const b = new URLSearchParams(location.search).get('brief')
    return b === 'morning' || b === 'evening' ? b : null
  })
  const [report, setReport] = useState(false)
  const today = localToday()
  const visible = VIEWS.filter((v) => ['today', 'tomorrow', 'someday'].includes(v) || filterView(tasks, v, today).length > 0)
  const list = filterView(tasks, view, today)
  const offerUndo = (text: string, u: Undo | null) => u && toast(text, { label: t('undo'), run: () => undoLocal(u) })
  const cats = categories.filter((c) => !c.deleted_at)

  return (
    <div class="userapp">
      <header class="topbar">
        <h1 class="topbar-title">{t('appName')}</h1>
        <SyncBadge />
        <button class="icon-btn" aria-label={t('thinkWithMe')} title={t('thinkWithMe')} onClick={() => navigate('/think')}><MessagesSquare size={20} aria-hidden="true" /></button>
        <button class="icon-btn" aria-label={t('eveningReview')} title={t('eveningReview')} onClick={() => setBrief('evening')}><Sunset size={20} aria-hidden="true" /></button>
        <button class="icon-btn" aria-label={t('weeklyReport')} title={t('weeklyReport')} onClick={() => setReport(true)}><ChartColumn size={20} aria-hidden="true" /></button>
        {user?.is_admin && <button class="icon-btn" aria-label={t('toAdmin')} onClick={() => navigate('/admin')}><Shield size={20} aria-hidden="true" /></button>}
        <button class="icon-btn" aria-label={t('settings')} onClick={() => navigate('/settings')}><Settings size={20} aria-hidden="true" /></button>
      </header>
      <nav class="tabs" role="tablist" aria-label={t('tasks')}>
        {visible.map((v) => {
          const n = v === 'done' ? 0 : filterView(tasks, v, today).length
          return (
            <button role="tab" aria-selected={v === view} class={`tab ${v === view ? 'tab-on' : ''}`} onClick={() => setView(v)}>
              {t(LABEL[v])}{n > 0 && <span class="tab-count">{digits(n, lang)}</span>}
            </button>
          )
        })}
      </nav>
      <main class="tasklist">
        {list.length === 0 && <p class="empty">{t(view === 'today' ? 'emptyToday' : 'emptyList')}</p>}
        <ul>
          {list.map((task) => {
            const done = !!task.done_at
            return (
              <li class={`taskrow${done ? ' done' : ''}`} key={task.id}>
                <button class="tick" role="checkbox" aria-checked={done} aria-label={t(done ? 'markUndone' : 'markDone', { t: task.title })}
                  onClick={() => { const u = setDone(task.id, !done); if (!done) offerUndo(t('taskDone', { t: task.title }), u) }}>
                  <span class="tick-box" aria-hidden="true" />
                </button>
                <button class="taskrow-main" onClick={() => setEditing(task)}>
                  <span class="taskrow-title">{task.important && <Star size={14} class="accent" aria-hidden="true" />}{task.title}</span>
                  <span class="taskrow-meta">
                    {task.person && <span>{task.person}</span>}
                    {task.due_date && view !== 'today' && view !== 'tomorrow' && <span>{formatDate(task.due_date, lang, calendar)}</span>}
                    {task.due_time && <span dir="ltr">{digits(task.due_time, lang)}</span>}
                    {task.remind_at && !done && <Bell size={13} aria-hidden="true" />}
                    {task.recurrence && <Repeat size={13} aria-hidden="true" />}
                    {task.category_id && <span>{cats.find((c) => c.id === task.category_id)?.name}</span>}
                  </span>
                </button>
              </li>
            )
          })}
        </ul>
      </main>
      <button class="fab" aria-label={t('newTask')} onClick={() => setEditing('new')}><Plus size={24} aria-hidden="true" /></button>
      <CommandBar speakReplies={speakPref()} />
      {brief && <BriefCard kind={brief} onClose={() => { setBrief(null); history.replaceState(null, '', '/') }} />}
      {report && <WeeklyReport onClose={() => setReport(false)} />}
      {editing && (
        <TaskEditor
          task={editing === 'new' ? null : editing}
          initial={{ due_date: view === 'today' ? today : view === 'tomorrow' ? addDays(today, 1) : null, kind: view === 'ideas' ? 'idea' : view === 'followups' ? 'followup' : 'task' }}
          categories={cats}
          onSave={(d) => { editing === 'new' ? addTask(d) : editTask(editing.id, d); setEditing(null) }}
          onDelete={editing === 'new' ? undefined : () => { offerUndo(t('taskDeleted', { t: editing.title }), removeTask(editing.id)); setEditing(null) }}
          onClose={() => setEditing(null)}
        />
      )}
    </div>
  )
}

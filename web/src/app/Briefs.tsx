import { useEffect, useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { digits, formatDate } from '../i18n'
import { useStore } from '../store'
import { Button, Modal, Notice, toast, useT } from '../ui'
import { sync, type Task } from './local'

interface Brief { kind: 'morning' | 'evening'; title: string; body: string; left?: Task[] }

/** Morning brief or evening review as a card (opened from a notification, or from the top bar). */
export function BriefCard({ kind, onClose }: { kind: 'morning' | 'evening'; onClose: () => void }) {
  const t = useT()
  const { lang } = useStore()
  const [b, setB] = useState<Brief | null>(null)
  const [error, setError] = useState('')
  useEffect(() => { api<Brief>(`/api/briefs/${kind}`).then(setB, (e: ApiError) => setError(e.message)) }, [kind])
  const move = async () => {
    try {
      const r = await api('/api/review/move-to-tomorrow', { body: {} })
      await sync()
      onClose()
      toast(t('movedToTomorrow', { n: digits(r.moved, lang) }), r.batch_id ? {
        label: t('undo'), run: () => api('/api/undo', { body: { batch_id: r.batch_id } }).then(() => sync()),
      } : undefined)
    } catch (e) { setError(e instanceof ApiError ? e.message : String(e)) }
  }
  return (
    <Modal title={b?.title || t(kind === 'morning' ? 'morningBrief' : 'eveningReview')} onClose={onClose}>
      <div class="editor">
        {error && <Notice kind="error">{error}</Notice>}
        {!b && !error && <p class="muted">{t('loading')}</p>}
        {b && <p class="reply">{b.body}</p>}
        <div class="actions">
          <span class="spacer" />
          <Button onClick={onClose}>{t('close')}</Button>
          {b?.left && b.left.length > 0 && <Button variant="primary" onClick={move}>{t('moveToTomorrow')}</Button>}
        </div>
      </div>
    </Modal>
  )
}

interface Report {
  from: string; to: string; done_count: number; created_count: number; per_day: { date: string; done: number }[]
  by_category: { category: string | null; done: number }[]; overdue: Task[]; followups_open: number
}

export function WeeklyReport({ onClose }: { onClose: () => void }) {
  const t = useT()
  const { lang, calendar } = useStore()
  const [r, setR] = useState<Report | null>(null)
  const [error, setError] = useState('')
  useEffect(() => { api<Report>('/api/report/weekly').then(setR, (e: ApiError) => setError(e.message)) }, [])
  const max = Math.max(1, ...(r?.per_day.map((d) => d.done) ?? [1]))
  const day = (iso: string) => new Intl.DateTimeFormat(lang === 'fa' ? 'fa-IR' : 'en-US', { weekday: 'short', timeZone: 'UTC' }).format(new Date(iso + 'T12:00:00Z'))
  return (
    <Modal title={t('weeklyReport')} onClose={onClose}>
      {error && <Notice kind="error">{error}</Notice>}
      {!r && !error && <p class="muted">{t('loading')}</p>}
      {r && (
        <div class="report">
          <p class="muted">{formatDate(r.from, lang, calendar)} – {formatDate(r.to, lang, calendar)}</p>
          <div class="report-stats">
            <strong>{t('reportDone', { n: digits(r.done_count, lang) })}</strong>
            <span>{t('reportCreated', { n: digits(r.created_count, lang) })}</span>
            <span>{t('reportFollowups', { n: digits(r.followups_open, lang) })}</span>
          </div>
          {/* Bars carry their number as text too: colour and height are never the only signal. */}
          <ul class="report-bars" aria-label={t('weeklyReport')}>
            {r.per_day.map((d) => (
              <li aria-label={t('dayDone', { d: day(d.date), n: digits(d.done, lang) })}>
                <span class="report-n" aria-hidden="true">{digits(d.done, lang)}</span>
                <span class="report-bar" style={{ height: `${(d.done / max) * 100}%` }} aria-hidden="true" />
                <span class="report-day" aria-hidden="true">{day(d.date)}</span>
              </li>
            ))}
          </ul>
          {r.by_category.length > 0 && (
            <>
              <h3>{t('reportByCategory')}</h3>
              <ul class="plain">{r.by_category.map((c) => <li>{c.category ?? t('noCategory')}: {digits(c.done, lang)}</li>)}</ul>
            </>
          )}
          {r.overdue.length > 0 && (
            <>
              <h3>{t('reportOverdue')}</h3>
              <ul class="plain">{r.overdue.map((x) => <li>{x.title}</li>)}</ul>
            </>
          )}
        </div>
      )}
    </Modal>
  )
}

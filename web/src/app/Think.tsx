import { ArrowLeft, ArrowRight, MessageSquarePlus, Send } from 'lucide-preact'
import { useEffect, useRef, useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { navigate } from '../router'
import { useStore } from '../store'
import { Notice, toast, useT } from '../ui'
import { sync } from './local'

interface Msg { role: 'user' | 'assistant'; content: string }
const KEY = 'dabir.think'

/** "Think with me": a longer conversation with the thinking model. It changes tasks only when asked, with Undo. */
export function ThinkPage() {
  const t = useT()
  const { lang, user } = useStore()
  const key = `${KEY}.${user!.id}`
  const [conv, setConv] = useState<string | null>(() => localStorage.getItem(key))
  const [msgs, setMsgs] = useState<Msg[]>([])
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const end = useRef<HTMLDivElement>(null)
  const Back = lang === 'fa' ? ArrowRight : ArrowLeft

  useEffect(() => {
    if (!conv) return
    api<{ messages: Msg[] }>(`/api/agent/conversations/${conv}`)
      .then((r) => setMsgs(r.messages.filter((m) => (m.role === 'user' || m.role === 'assistant') && m.content)))
      .catch(() => { localStorage.removeItem(key); setConv(null) }) // gone (expired or another device): start fresh
  }, [])
  useEffect(() => end.current?.scrollIntoView({ block: 'end' }), [msgs, busy])

  const send = async (e: Event) => {
    e.preventDefault()
    const q = text.trim()
    if (!q || busy) return
    setMsgs((m) => [...m, { role: 'user', content: q }])
    setText('')
    setBusy(true)
    setError('')
    try {
      const r = await api('/api/agent/message', { body: { text: q, conversation_id: conv, mode: 'think' } })
      setConv(r.conversation_id)
      localStorage.setItem(key, r.conversation_id)
      setMsgs((m) => [...m, { role: 'assistant', content: r.reply }])
      if (r.actions.length) {
        sync()
        toast(r.actions.map((a: { summary: string }) => a.summary).join('، '), {
          label: t('undo'), run: () => api('/api/undo', { body: { batch_id: r.batch_id } }).then(() => sync()),
        })
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.message : String(err))
      setText(q)
      setMsgs((m) => m.slice(0, -1))
    } finally { setBusy(false) }
  }

  const fresh = () => { localStorage.removeItem(key); setConv(null); setMsgs([]); setError('') }

  return (
    <div class="think">
      <header class="topbar">
        <button class="icon-btn" aria-label={t('back')} onClick={() => navigate('/')}><Back size={20} aria-hidden="true" /></button>
        <h1 class="topbar-title">{t('thinkWithMe')}</h1>
        <button class="icon-btn" aria-label={t('newChat')} title={t('newChat')} onClick={fresh}><MessageSquarePlus size={20} aria-hidden="true" /></button>
      </header>
      <div class="think-log" role="log" aria-live="polite">
        {msgs.length === 0 && <p class="muted think-hint">{t('thinkHint')}</p>}
        {msgs.map((m) => <p class={`bubble ${m.role}`} dir="auto">{m.content}</p>)}
        {busy && <p class="bubble assistant muted"><span class="spinner" aria-hidden="true" /> {t('thinking')}</p>}
        {error && <Notice kind="error">{error}</Notice>}
        <div ref={end} />
      </div>
      <form class="commandbar-row think-bar" onSubmit={send}>
        <textarea class="commandbar-input" rows={1} value={text} maxLength={4000} aria-label={t('thinkPlaceholder')} placeholder={t('thinkPlaceholder')}
          onInput={(e) => setText(e.currentTarget.value)}
          onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) send(e) }} />
        <button class="round-btn" type="submit" aria-label={t('send')} disabled={busy || !text.trim()}><Send size={22} aria-hidden="true" class="flip-rtl" /></button>
      </form>
    </div>
  )
}

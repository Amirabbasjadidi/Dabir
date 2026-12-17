import { Camera, FileAudio, Mic, Send } from 'lucide-preact'
import { useRef, useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { digits } from '../i18n'
import { useStore } from '../store'
import { Button, Field, Modal, Notice, toast, useT } from '../ui'
import { sync } from './local'

/** The browser may use the microphone only on HTTPS (or localhost). Over plain HTTP the bar offers a file instead. */
export const canRecord = () => typeof window !== 'undefined' && window.isSecureContext && !!navigator.mediaDevices?.getUserMedia && typeof MediaRecorder !== 'undefined'

interface Plan { plan_id: string; reply: string; actions: { summary: string }[]; conversation_id: string }
type Busy = '' | 'recording' | 'transcribing' | 'reading' | 'thinking'

let conversation: string | null = null

/** Speaks a reply: the browser's own voice for the language if it has one, else the server's speech (if enabled). */
async function speak(text: string, lang: string) {
  const voices = speechSynthesis?.getVoices?.() ?? []
  if (voices.some((v) => v.lang.toLowerCase().startsWith(lang))) {
    const u = new SpeechSynthesisUtterance(text)
    u.lang = lang === 'fa' ? 'fa-IR' : 'en-US'
    speechSynthesis.speak(u)
    return
  }
  try {
    const r = await api<Response>('/api/tts', { body: { text }, raw: true })
    new Audio(URL.createObjectURL(await r.blob())).play().catch(() => {})
  } catch { /* no voice: the reply is on screen */ }
}

/** Phone photos are large; the handwriting reads fine at 1600 px, so send that as JPEG. */
async function shrink(f: File): Promise<Blob> {
  try {
    const img = await createImageBitmap(f)
    const k = Math.min(1, 1600 / Math.max(img.width, img.height))
    const canvas = document.createElement('canvas')
    canvas.width = Math.round(img.width * k)
    canvas.height = Math.round(img.height * k)
    canvas.getContext('2d')!.drawImage(img, 0, 0, canvas.width, canvas.height)
    return await new Promise((ok) => canvas.toBlob((b) => ok(b ?? f), 'image/jpeg', 0.85))
  } catch { return f } // an image the browser cannot decode goes as it is; the server checks its type
}

export function CommandBar({ speakReplies }: { speakReplies: boolean }) {
  const t = useT()
  const { lang } = useStore()
  const [text, setText] = useState('')
  const [busy, setBusy] = useState<Busy>('')
  const [proposal, setProposal] = useState<{ transcript: string; plan: Plan | null; selected: boolean[]; thinking: boolean; error: string } | null>(null)
  const rec = useRef<{ r: MediaRecorder; chunks: Blob[]; at: number } | null>(null)
  const file = useRef<HTMLInputElement>(null)
  const photo = useRef<HTMLInputElement>(null)
  const [source, setSource] = useState<'voice' | 'photo'>('voice')
  const recordable = canRecord()

  const undoable = (reply: string, batch: string | null) => {
    sync()
    toast(reply, batch ? { label: t('undo'), run: () => api('/api/undo', { body: { batch_id: batch } }).then(() => sync()).catch(() => {}) } : undefined)
  }
  const fail = (e: unknown) => toast(e instanceof ApiError ? e.message : String(e))

  const send = async (e?: Event) => {
    e?.preventDefault()
    const msg = text.trim()
    if (!msg || busy) return
    setBusy('thinking')
    try {
      const r = await api('/api/agent/message', { body: { text: msg, conversation_id: conversation } })
      conversation = r.conversation_id
      setText('')
      undoable(r.reply, r.batch_id)
    } catch (err) { fail(err) } finally { setBusy('') }
  }

  const plan = async (transcript: string, from: 'voice' | 'photo' = source) => {
    setSource(from)
    setProposal({ transcript, plan: null, selected: [], thinking: true, error: '' })
    try {
      const p: Plan = await api('/api/agent/plan', { body: { text: transcript, source: from, conversation_id: conversation } })
      conversation = p.conversation_id
      setProposal({ transcript, plan: p, selected: p.actions.map(() => true), thinking: false, error: '' })
      if (speakReplies && p.reply) speak(p.reply, lang)
    } catch (err) {
      setProposal({ transcript, plan: null, selected: [], thinking: false, error: err instanceof ApiError ? err.message : String(err) })
    }
  }

  const transcribe = async (blob: Blob, name: string) => {
    setBusy('transcribing')
    try {
      const form = new FormData()
      form.append('file', blob, name)
      const r = await api('/api/agent/transcribe', { form })
      setBusy('')
      plan(r.transcript, 'voice') // the transcript shows at once; the plan follows
    } catch (err) { setBusy(''); fail(err) }
  }

  const readPhoto = async (f: File) => {
    setBusy('reading')
    try {
      const form = new FormData()
      const img = await shrink(f)
      form.append('file', img, img.type === 'image/jpeg' ? 'page.jpg' : f.name)
      const r = await api('/api/agent/read-photo', { form })
      setBusy('')
      if (!r.transcript.trim()) { toast(t('photoNothing')); return }
      plan(r.transcript, 'photo')
    } catch (err) { setBusy(''); fail(err) }
  }

  const start = async () => {
    if (busy) return
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
      const r = new MediaRecorder(stream)
      const chunks: Blob[] = []
      r.ondataavailable = (e) => chunks.push(e.data)
      r.onstop = () => {
        stream.getTracks().forEach((tr) => tr.stop())
        const long = Date.now() - (rec.current?.at ?? 0) > 600
        rec.current = null
        if (!long) { setBusy(''); return }
        const type = r.mimeType || 'audio/webm'
        transcribe(new Blob(chunks, { type }), type.includes('mp4') ? 'voice.m4a' : 'voice.webm')
      }
      r.start()
      rec.current = { r, chunks, at: Date.now() }
      setBusy('recording')
    } catch { toast(t('micNeeded')) }
  }
  const stop = () => rec.current?.r.state === 'recording' && rec.current.r.stop()

  // Hold to talk; a quick tap keeps listening until the next tap (keyboard and screen-reader users cannot hold).
  const down = useRef(0)
  const onPointerDown = (e: PointerEvent) => { e.preventDefault(); if (busy === 'recording') { stop(); return } down.current = Date.now(); start() }
  const onPointerUp = () => { if (down.current && Date.now() - down.current > 400) stop(); down.current = 0 }

  const apply = async () => {
    const p = proposal?.plan
    if (!p) return
    const selected = proposal!.selected.flatMap((on, i) => (on ? [i] : []))
    setProposal(null)
    try {
      const r = await api('/api/agent/apply', { body: { plan_id: p.plan_id, selected } })
      undoable(t('applied', { n: digits(r.applied.length, lang) }), r.batch_id)
    } catch (err) { fail(err) }
  }

  const status = { recording: t('listening'), transcribing: t('transcribing'), reading: t('readingPhoto'), thinking: t('thinking'), '': '' }[busy]
  return (
    <div class="commandbar">
      {status && <p class="commandbar-status" role="status">{status}</p>}
      <form class="commandbar-row" onSubmit={send}>
        <input ref={photo} type="file" accept="image/*" hidden data-testid="photo-file"
          onChange={(e) => { const f = e.currentTarget.files?.[0]; if (f) readPhoto(f); e.currentTarget.value = '' }} />
        <button type="button" class="round-btn ghost" aria-label={t('notebookPhoto')} title={t('notebookPhoto')} disabled={!!busy} onClick={() => photo.current?.click()}>
          <Camera size={22} aria-hidden="true" />
        </button>
        <input class="commandbar-input" value={text} onInput={(e) => setText(e.currentTarget.value)} disabled={!!busy}
          placeholder={t(recordable ? 'typeCommand' : 'typeCommandNoMic')} aria-label={t(recordable ? 'typeCommand' : 'typeCommandNoMic')} maxLength={4000} />
        {text.trim() ? (
          <button class="round-btn" type="submit" aria-label={t('send')} disabled={!!busy}><Send size={22} aria-hidden="true" class="flip-rtl" /></button>
        ) : recordable ? (
          <button type="button" class={`round-btn${busy === 'recording' ? ' recording' : ''}`} aria-label={t('holdToTalk')} aria-pressed={busy === 'recording'}
            disabled={busy === 'transcribing' || busy === 'thinking'} onPointerDown={onPointerDown} onPointerUp={onPointerUp} onPointerCancel={onPointerUp}
            onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); busy === 'recording' ? stop() : start() } }}
            onContextMenu={(e) => e.preventDefault()}>
            <Mic size={22} aria-hidden="true" />
          </button>
        ) : (
          <>
            <input ref={file} type="file" accept="audio/*" hidden data-testid="audio-file"
              onChange={(e) => { const f = e.currentTarget.files?.[0]; if (f) transcribe(f, f.name); e.currentTarget.value = '' }} />
            <button type="button" class="round-btn" aria-label={t('uploadAudio')} title={t('httpVoiceNote')} disabled={!!busy} onClick={() => file.current?.click()}>
              <FileAudio size={22} aria-hidden="true" />
            </button>
          </>
        )}
      </form>
      {proposal && (
        <Modal title={t('confirmTitle')} onClose={() => { speechSynthesis?.cancel?.(); setProposal(null) }}>
          <div class="editor">
            <Field label={t('transcript')}>
              <textarea rows={source === 'photo' ? 5 : 2} value={proposal.transcript} onInput={(e) => setProposal({ ...proposal, transcript: e.currentTarget.value })} />
            </Field>
            {proposal.thinking && <p class="muted" role="status"><span class="spinner" aria-hidden="true" /> {t('thinking')}</p>}
            {proposal.error && <Notice kind="error">{proposal.error}</Notice>}
            {proposal.plan?.reply && <p class="reply" aria-live="polite">{proposal.plan.reply}</p>}
            {proposal.plan?.actions.map((a, i) => (
              <label class="check">
                <input type="checkbox" checked={proposal.selected[i]} onChange={(e) => {
                  const s = [...proposal.selected]; s[i] = e.currentTarget.checked; setProposal({ ...proposal, selected: s })
                }} />{a.summary}
              </label>
            ))}
            <div class="actions">
              <Button type="button" onClick={() => plan(proposal.transcript)} disabled={proposal.thinking || !proposal.transcript.trim()}>{t('replan')}</Button>
              <span class="spacer" />
              {proposal.plan && proposal.plan.actions.length === 0 ? (
                <Button variant="primary" onClick={() => setProposal(null)}>{t('ok')}</Button>
              ) : (
                <Button variant="primary" onClick={apply} disabled={proposal.thinking || !proposal.plan || !proposal.selected.some(Boolean)}>{t('apply')}</Button>
              )}
            </div>
          </div>
        </Modal>
      )}
    </div>
  )
}

// Shared UI pieces following design/DESIGN.md.
import type { ButtonHTMLAttributes, ComponentChildren } from 'preact'
import { useEffect, useRef, useState } from 'preact/hooks'
import { useStore } from './store'
import { strings, type StringKey } from './strings'
import { X } from 'lucide-preact'

export function useT() {
  const { lang } = useStore()
  return (key: StringKey, vars: Record<string, string | number> = {}) =>
    strings[lang][key].replace(/\{(\w+)\}/g, (_, k) => String(vars[k] ?? ''))
}

type BtnProps = ButtonHTMLAttributes<HTMLButtonElement> & { variant?: 'primary' | 'ghost' | 'danger'; busy?: boolean }
export function Button({ variant = 'ghost', busy, children, class: cls, ...rest }: BtnProps) {
  return (
    <button class={`btn btn-${variant} ${cls || ''}`} disabled={busy || rest.disabled} aria-busy={busy} {...(rest as any)}>
      {busy && <span class="spinner" aria-hidden="true" />}
      {children}
    </button>
  )
}

export function Field({ label, hint, error, children }: { label: string; hint?: string; error?: string; children: ComponentChildren }) {
  return (
    <label class="field">
      <span class="field-label">{label}</span>
      {children}
      {hint && !error && <span class="field-hint">{hint}</span>}
      {error && <span class="field-error" role="alert">{error}</span>}
    </label>
  )
}

export function Notice({ kind = 'warning', children }: { kind?: 'warning' | 'error' | 'info' | 'success'; children: ComponentChildren }) {
  return <div class={`notice notice-${kind}`} role={kind === 'error' ? 'alert' : 'status'}>{children}</div>
}

export function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ComponentChildren }) {
  const ref = useRef<HTMLDialogElement>(null)
  const t = useT()
  useEffect(() => {
    const d = ref.current!
    if (!d.open) d.showModal?.()
    const close = () => onClose()
    d.addEventListener('close', close)
    return () => d.removeEventListener('close', close)
  }, [])
  return (
    <dialog ref={ref} class="modal" aria-label={title}>
      <header class="modal-head">
        <h2>{title}</h2>
        <button class="icon-btn" aria-label={t('close')} onClick={() => ref.current?.close()}><X size={20} aria-hidden="true" /></button>
      </header>
      <div class="modal-body">{children}</div>
    </dialog>
  )
}

let toastSetter: ((t: { text: string; action?: { label: string; run: () => void } } | null) => void) | null = null
export function toast(text: string, action?: { label: string; run: () => void }) {
  toastSetter?.({ text, action })
}
export function Toasts() {
  const [msg, setMsg] = useState<{ text: string; action?: { label: string; run: () => void } } | null>(null)
  useEffect(() => { toastSetter = setMsg; return () => { toastSetter = null } }, [])
  useEffect(() => {
    if (!msg) return
    const id = setTimeout(() => setMsg(null), 6000)
    return () => clearTimeout(id)
  }, [msg])
  if (!msg) return null
  return (
    <div class="toast" role="status" aria-live="polite">
      <span>{msg.text}</span>
      {msg.action && <button class="toast-action" onClick={() => { msg.action!.run(); setMsg(null) }}>{msg.action.label}</button>}
    </div>
  )
}

import { KeyRound, QrCode, Smartphone, Trash2, UserPlus } from 'lucide-preact'
import { useEffect, useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { digits } from '../i18n'
import { useStore } from '../store'
import { Button, Field, Modal, Notice, toast, useT } from '../ui'
import { PairingDialog } from './Pairing'

interface Device { id: number; name: string; platform: string; last_seen: string | null }
interface AdminUser { id: number; username: string; display_name: string; is_admin: boolean; disabled: boolean; lang: string; tone: string; devices: Device[]; open_tasks: number }

export function UsersTab() {
  const t = useT()
  const { lang, user: me } = useStore()
  const [users, setUsers] = useState<AdminUser[] | null>(null)
  const [error, setError] = useState('')
  const [adding, setAdding] = useState(false)
  const [pairing, setPairing] = useState<number | null>(null)
  const [password, setPassword] = useState('')
  const load = () => api<AdminUser[]>('/api/admin/users').then(setUsers, (e: ApiError) => setError(e.message))
  useEffect(() => { load() }, [])
  const act = async (fn: () => Promise<any>) => {
    try { await fn(); await load() } catch (e) { toast((e as ApiError).message) }
  }
  if (error) return <Notice kind="error">{error}</Notice>
  if (!users) return <p class="muted">{t('loading')}</p>
  return (
    <section>
      <div class="section-head">
        <h2>{t('users')}</h2>
        <Button variant="primary" onClick={() => setAdding(true)}><UserPlus size={18} aria-hidden="true" /> {t('addUser')}</Button>
      </div>
      {password && <Notice kind="info"><span dir="auto">{t('newPasswordIs', { p: password })}</span></Notice>}
      <ul class="list">
        {users.map((u) => (
          <li class="card user-row" key={u.id} data-testid={`user-${u.username}`}>
            <div class="user-main">
              <strong>{u.display_name || u.username}</strong> <span class="muted" dir="ltr">@{u.username}</span>
              {u.is_admin && <span class="chip">{t('isAdmin')}</span>}
              {u.disabled && <span class="chip chip-warn">{t('disabled')}</span>}
              <div class="muted">{digits(u.open_tasks, lang)} {t('openTasks')}</div>
            </div>
            <div class="row-actions">
              <Button onClick={() => setPairing(u.id)}><QrCode size={18} aria-hidden="true" /> {t('pairDevice')}</Button>
              <Button onClick={() => act(async () => {
                const r = await api(`/api/admin/users/${u.id}`, { method: 'PATCH', body: { reset_password: true } })
                setPassword(r.password)
              })}><KeyRound size={18} aria-hidden="true" /> {t('resetPassword')}</Button>
              <label class="toggle">
                <input type="checkbox" checked={u.disabled} disabled={u.id === me?.id}
                  onChange={(e) => act(() => api(`/api/admin/users/${u.id}`, { method: 'PATCH', body: { disabled: e.currentTarget.checked } }))} />
                {t('disabled')}
              </label>
              <Button variant="danger" disabled={u.id === me?.id} aria-label={`${t('delete')} ${u.username}`} onClick={() => {
                if (confirm(t('confirmDeleteUser', { u: u.username }))) act(() => api(`/api/admin/users/${u.id}`, { method: 'DELETE' }))
              }}><Trash2 size={18} aria-hidden="true" /></Button>
            </div>
            <details class="devices">
              <summary><Smartphone size={16} aria-hidden="true" /> {t('devices')} ({digits(u.devices.length, lang)})</summary>
              {u.devices.length === 0 && <p class="muted">{t('noDevices')}</p>}
              <ul>
                {u.devices.map((d) => (
                  <li key={d.id} class="device">
                    <span>{d.name} <span class="muted">· {d.platform}</span></span>
                    <Button onClick={() => act(() => api(`/api/admin/devices/${d.id}`, { method: 'DELETE' }))}>{t('revoke')}</Button>
                  </li>
                ))}
              </ul>
            </details>
          </li>
        ))}
      </ul>
      {adding && <AddUser onClose={() => setAdding(false)} onAdded={(p) => { setAdding(false); setPassword(p || ''); load() }} />}
      {pairing !== null && <PairingDialog path={`/api/admin/users/${pairing}/pair`} onClose={() => { setPairing(null); load() }} />}
    </section>
  )
}

function AddUser({ onClose, onAdded }: { onClose: () => void; onAdded: (password: string | null) => void }) {
  const t = useT()
  const [form, setForm] = useState({ username: '', display_name: '', is_admin: false, lang: 'fa' })
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const submit = async (e: Event) => {
    e.preventDefault()
    setBusy(true)
    try {
      const r = await api('/api/admin/users', { body: form })
      onAdded(r.password)
    } catch (err) {
      setError((err as ApiError).message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <Modal title={t('addUser')} onClose={onClose}>
      <form class="stack" onSubmit={submit}>
        <Field label={t('username')}>
          <input required pattern="[A-Za-z0-9_.\-]{2,32}" dir="ltr" value={form.username} onInput={(e) => setForm({ ...form, username: e.currentTarget.value })} />
        </Field>
        <Field label={t('displayName')}>
          <input value={form.display_name} onInput={(e) => setForm({ ...form, display_name: e.currentTarget.value })} />
        </Field>
        <Field label={t('language')}>
          <select value={form.lang} onChange={(e) => setForm({ ...form, lang: e.currentTarget.value })}>
            <option value="fa">فارسی</option><option value="en">English</option>
          </select>
        </Field>
        <label class="toggle"><input type="checkbox" checked={form.is_admin} onChange={(e) => setForm({ ...form, is_admin: e.currentTarget.checked })} /> {t('isAdmin')}</label>
        {error && <Notice kind="error">{error}</Notice>}
        <Button variant="primary" type="submit" busy={busy}>{t('add')}</Button>
      </form>
    </Modal>
  )
}

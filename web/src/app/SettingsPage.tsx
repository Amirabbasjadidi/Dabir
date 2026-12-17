import { ArrowLeft, ArrowRight, Download, LogOut, Smartphone } from 'lucide-preact'
import { useEffect, useState } from 'preact/hooks'
import { PairingDialog } from '../admin/Pairing'
import { api } from '../api'
import { digits, formatDate, type Calendar, type Lang } from '../i18n'
import { ChangePassword } from '../pages/Auth'
import { navigate } from '../router'
import { setState, useStore, type Theme, type User } from '../store'
import { Button, Field, Notice, toast, useT } from '../ui'
import { sync, useLocal, wipeAll } from './local'
import { disablePush, enablePush, pushState, type PushState } from './push'

interface Device { id: number; name: string; platform: string; created_at: string; last_seen: string; current: boolean }

let installPrompt: any = null
if (typeof window !== 'undefined') addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); installPrompt = e })

export async function signOut() {
  await api('/api/auth/logout', { method: 'POST' }).catch(() => {})
  wipeAll() // a shared browser keeps nothing of this user
  setState({ token: null, user: null })
}

function Choice<T extends string>({ label, value, options, onPick }: { label: string; value: T; options: [T, string][]; onPick: (v: T) => void }) {
  return (
    <fieldset class="choice">
      <legend>{label}</legend>
      {options.map(([v, l]) => <button type="button" class={`pill${v === value ? ' on' : ''}`} aria-pressed={v === value} onClick={() => onPick(v)}>{l}</button>)}
    </fieldset>
  )
}

export function SettingsPage() {
  const t = useT()
  const { user, lang, calendar, theme } = useStore()
  const { pending, lastSync } = useLocal()
  const [devices, setDevices] = useState<Device[]>([])
  const [pairing, setPairing] = useState(false)
  const [vocab, setVocab] = useState(user!.vocabulary.join('\n'))
  const [speak, setSpeak] = useState(localStorage.getItem('dabir.speak') !== '0')
  const loadDevices = () => api<Device[]>('/api/devices').then(setDevices, () => {})
  useEffect(() => { loadDevices() }, [])
  const save = (patch: Partial<User>) => api<User>('/api/me', { method: 'PATCH', body: patch }).then((u) => setState({ user: u }), (e) => toast(e.message))
  const Back = lang === 'fa' ? ArrowRight : ArrowLeft

  return (
    <div class="settings">
      <header class="topbar">
        <button class="icon-btn" aria-label={t('back')} onClick={() => navigate('/')}><Back size={20} aria-hidden="true" /></button>
        <h1 class="topbar-title">{t('settings')}</h1>
      </header>
      <main class="page">
        <section>
          <h2>{t('profile')}</h2>
          <Choice<Lang> label={t('language')} value={lang} options={[['fa', 'فارسی'], ['en', 'English']]}
            onPick={(l) => save({ lang: l, calendar: l === 'fa' ? 'jalali' : 'gregorian' })} />
          <Choice<Theme> label={t('theme')} value={theme} options={[['system', t('themeSystem')], ['light', t('themeLight')], ['dark', t('themeDark')]]}
            onPick={(th) => save({ theme: th })} />
          <Choice<Calendar> label={t('calendar')} value={calendar} options={[['jalali', t('jalali')], ['gregorian', t('gregorian')]]}
            onPick={(c) => save({ calendar: c })} />
          <Choice label={t('tone')} value={user!.tone} options={[['friendly', t('toneFriendly')], ['formal', t('toneFormal')], ['casual', t('toneCasual')], ['short', t('toneShort')]]}
            onPick={(tone) => save({ tone })} />
          <label class="check"><input type="checkbox" checked={speak} onChange={(e) => {
            setSpeak(e.currentTarget.checked); localStorage.setItem('dabir.speak', e.currentTarget.checked ? '1' : '0')
          }} />{t('speakReplies')}</label>
          <Field label={t('vocabulary')}>
            <textarea rows={4} value={vocab} onInput={(e) => setVocab(e.currentTarget.value)} />
          </Field>
          <Button onClick={() => save({ vocabulary: vocab.split('\n').map((s) => s.trim()).filter(Boolean) }).then(() => toast(t('saved')))}>{t('save')}</Button>
        </section>

        <section>
          <h2>{t('server')}</h2>
          {pending > 0 && <p>{t('syncPending', { n: digits(pending, lang) })}</p>}
          {lastSync > 0 && <p class="muted">{t('syncedAt', { t: formatDate(new Date(lastSync).toISOString().slice(0, 10), lang, calendar) + ' ' + digits(new Date(lastSync).toTimeString().slice(0, 5), lang) })}</p>}
          <Button onClick={() => sync()}>{t('syncNow')}</Button>
          {!window.isSecureContext && <Notice kind="info">{t('httpVoiceNote')}</Notice>}
          {installPrompt && <Button onClick={() => installPrompt.prompt()}><Download size={18} aria-hidden="true" /> {t('installApp')}</Button>}
        </section>

        <Notifications />

        <section>
          <h2>{t('devices')}</h2>
          <ul class="devices-list">
            {devices.map((d) => (
              <li>
                <Smartphone size={18} aria-hidden="true" />
                <span>{d.name} {d.current && <em class="muted">({t('thisDevice')})</em>}</span>
                {!d.current && <Button onClick={() => api(`/api/devices/${d.id}`, { method: 'DELETE' }).then(loadDevices)}>{t('revoke')}</Button>}
              </li>
            ))}
          </ul>
          <Button variant="primary" onClick={() => setPairing(true)}>{t('pairPhone')}</Button>
        </section>

        <section>
          <h2>{t('changePassword')}</h2>
          <ChangePassword onDone={() => toast(t('saved'))} />
        </section>

        <Button variant="danger" onClick={signOut}><LogOut size={18} aria-hidden="true" /> {t('signOut')}</Button>
      </main>
      {pairing && <PairingDialog path="/api/pair/codes" onClose={() => setPairing(false)} />}
    </div>
  )
}

function Notifications() {
  const t = useT()
  const { user } = useStore()
  const [state, setPush] = useState<PushState | null>(null)
  const [busy, setBusy] = useState(false)
  const [times, setTimes] = useState({ morning_time: user!.morning_time, evening_time: user!.evening_time })
  useEffect(() => { pushState().then(setPush) }, [])
  const run = (f: () => Promise<PushState>) => { setBusy(true); f().then(setPush, (e) => toast(String(e.message || e))).finally(() => setBusy(false)) }
  return (
    <section>
      <h2>{t('notifications')}</h2>
      {state === 'unsupported' && <Notice kind="info">{t('pushUnsupported')}</Notice>}
      {state === 'denied' && <Notice>{t('pushDenied')}</Notice>}
      {state === 'on' && <p>{t('pushOn')}</p>}
      {state === 'off' && <Button variant="primary" busy={busy} onClick={() => run(enablePush)}>{t('pushEnable')}</Button>}
      {state === 'on' && (
        <div class="row-actions">
          <Button onClick={() => api('/api/push/test', { method: 'POST' }).catch(() => {})}>{t('pushTest')}</Button>
          <Button busy={busy} onClick={() => run(disablePush)}>{t('pushDisable')}</Button>
        </div>
      )}
      {state && state !== 'unsupported' && <p class="muted">{t('pushBestEffort')}</p>}
      <fieldset class="choice">
        <legend>{t('briefTimes')}</legend>
        <label class="field">{t('morningBrief')}<input type="time" dir="ltr" value={times.morning_time} onChange={(e) => setTimes({ ...times, morning_time: e.currentTarget.value })} /></label>
        <label class="field">{t('eveningReview')}<input type="time" dir="ltr" value={times.evening_time} onChange={(e) => setTimes({ ...times, evening_time: e.currentTarget.value })} /></label>
      </fieldset>
      <Button onClick={() => api<User>('/api/me', { method: 'PATCH', body: times }).then((u) => { setState({ user: u }); toast(t('saved')) }, (e) => toast(e.message))}>{t('save')}</Button>
    </section>
  )
}

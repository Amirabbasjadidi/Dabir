import { useState } from 'preact/hooks'
import { api, ApiError } from '../api'
import { setState, useStore, type User } from '../store'
import { Button, Field, Notice, useT } from '../ui'
import { LangThemeBar } from './Prefs'

export function Login() {
  const t = useT()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const submit = async (e: Event) => {
    e.preventDefault()
    setBusy(true)
    setError('')
    try {
      const r = await api<{ token: string; user: User }>('/api/auth/login', {
        body: { username: username.trim(), password, device_name: deviceName(), platform: 'web' },
      })
      setState({ token: r.token, user: r.user })
    } catch (err) {
      setError((err as ApiError).message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <main class="auth">
      <LangThemeBar />
      <form class="card auth-card" onSubmit={submit}>
        <img src="/logo.svg" alt="" width={64} height={64} class="auth-logo" />
        <h1>{t('appName')}</h1>
        <p class="muted">{t('tagline')}</p>
        <Field label={t('username')}>
          <input name="username" autocomplete="username" required value={username} onInput={(e) => setUsername(e.currentTarget.value)} dir="ltr" />
        </Field>
        <Field label={t('password')}>
          <input name="password" type="password" autocomplete="current-password" required value={password} onInput={(e) => setPassword(e.currentTarget.value)} dir="ltr" />
        </Field>
        {error && <Notice kind="error">{error}</Notice>}
        <Button variant="primary" type="submit" busy={busy}>{busy ? t('signingIn') : t('signIn')}</Button>
      </form>
    </main>
  )
}

export function ChangePassword({ first, onDone }: { first?: boolean; onDone?: () => void }) {
  const t = useT()
  const { user } = useStore()
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [repeat, setRepeat] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const submit = async (e: Event) => {
    e.preventDefault()
    if (next !== repeat) return setError(t('passwordsDiffer'))
    setBusy(true)
    setError('')
    try {
      await api('/api/auth/password', { body: { current, new: next } })
      setState({ user: { ...user!, must_change_password: false } })
      onDone?.()
    } catch (err) {
      setError((err as ApiError).message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <form class="card auth-card" onSubmit={submit}>
      <h1>{t('changePassword')}</h1>
      {first && <p class="muted">{t('changePasswordFirst')}</p>}
      <Field label={t('currentPassword')}>
        <input type="password" autocomplete="current-password" required value={current} onInput={(e) => setCurrent(e.currentTarget.value)} dir="ltr" />
      </Field>
      <Field label={t('newPassword')} hint={t('passwordHint')}>
        <input type="password" autocomplete="new-password" required minLength={8} value={next} onInput={(e) => setNext(e.currentTarget.value)} dir="ltr" />
      </Field>
      <Field label={t('repeatPassword')}>
        <input type="password" autocomplete="new-password" required value={repeat} onInput={(e) => setRepeat(e.currentTarget.value)} dir="ltr" />
      </Field>
      {error && <Notice kind="error">{error}</Notice>}
      <Button variant="primary" type="submit" busy={busy}>{t('save')}</Button>
    </form>
  )
}

function deviceName(): string {
  const ua = navigator.userAgent
  const os = /iPhone/.test(ua) ? 'iPhone' : /iPad/.test(ua) ? 'iPad' : /Android/.test(ua) ? 'Android' : /Mac/.test(ua) ? 'Mac' : /Windows/.test(ua) ? 'Windows' : 'Linux'
  return `Web · ${os}`
}

import { render } from 'preact'
import { useEffect, useState } from 'preact/hooks'
import '@fontsource-variable/vazirmatn'
import '@fontsource-variable/inter'
import './tokens.css'
import './styles.css'
import { Admin } from './admin/Admin'
import { api } from './api'
import { ChangePassword, Login } from './pages/Auth'
import { UserApp } from './app/UserApp'
import { usePath } from './router'
import { applyDocument, setState, useStore } from './store'
import { Toasts, useT } from './ui'

function Root() {
  const { token, user } = useStore()
  const path = usePath()
  const t = useT()
  const [checked, setChecked] = useState(false)
  useEffect(() => {
    if (!token) { setChecked(true); return }
    api('/api/me').then((u) => setState({ user: u }), () => {}).finally(() => setChecked(true))
  }, [token])
  if (!checked) return <p class="center muted">{t('loading')}</p>
  if (!token || !user) return <Login />
  if (user.must_change_password) return <main class="auth"><ChangePassword first /></main>
  if (path.startsWith('/admin') && user.is_admin) return <Admin />
  return <UserApp />
}

applyDocument()
// Installable PWA with an offline shell on HTTPS; over plain HTTP (LAN mode) browsers allow no service worker.
if (import.meta.env.PROD && 'serviceWorker' in navigator && window.isSecureContext) navigator.serviceWorker.register('/sw.js').catch(() => {})
render(<><Root /><Toasts /></>, document.getElementById('app')!)

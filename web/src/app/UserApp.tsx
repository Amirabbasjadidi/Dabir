import { Settings } from 'lucide-preact'
import { navigate } from '../router'
import { useStore } from '../store'
import { useT } from '../ui'
import { LangThemeBar } from '../pages/Prefs'

/** The user app (Milestone 7). For now: a placeholder with a link to the admin panel. */
export function UserApp() {
  const t = useT()
  const { user } = useStore()
  return (
    <div>
      <header class="topbar">
        <h1 class="topbar-title">{t('appName')}</h1>
        <LangThemeBar />
        {user?.is_admin && <button class="icon-btn" aria-label={t('toAdmin')} onClick={() => navigate('/admin')}><Settings size={20} aria-hidden="true" /></button>}
      </header>
    </div>
  )
}

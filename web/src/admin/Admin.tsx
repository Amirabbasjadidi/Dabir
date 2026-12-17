import { ArrowLeft, ArrowRight, Bot, ChartColumn, LogOut, Server, Users } from 'lucide-preact'
import { useState } from 'preact/hooks'
import { api } from '../api'
import { LangThemeBar } from '../pages/Prefs'
import { navigate } from '../router'
import { setState, useStore } from '../store'
import { useT } from '../ui'
import { ProviderTab } from './Provider'
import { ServerTab } from './ServerTab'
import { UsageTab } from './Usage'
import { UsersTab } from './UsersTab'

const TABS = [
  { id: 'users', icon: Users, label: 'users' },
  { id: 'ai', icon: Bot, label: 'aiProvider' },
  { id: 'usage', icon: ChartColumn, label: 'usage' },
  { id: 'server', icon: Server, label: 'server' },
] as const

export function Admin() {
  const t = useT()
  const { lang } = useStore()
  const [tab, setTab] = useState<(typeof TABS)[number]['id']>(() => (location.hash.slice(1) as any) || 'users')
  const Back = lang === 'fa' ? ArrowRight : ArrowLeft
  const select = (id: typeof tab) => { setTab(id); history.replaceState(null, '', `#${id}`) }
  return (
    <div class="admin">
      <header class="topbar">
        <button class="icon-btn" aria-label={t('backToApp')} onClick={() => navigate('/')}><Back size={20} aria-hidden="true" /></button>
        <h1 class="topbar-title">{t('admin')}</h1>
        <LangThemeBar />
        <button class="icon-btn" aria-label={t('signOut')} onClick={async () => {
          await api('/api/auth/logout', { method: 'POST' }).catch(() => {})
          setState({ token: null, user: null })
        }}><LogOut size={20} aria-hidden="true" /></button>
      </header>
      <nav class="tabs" role="tablist">
        {TABS.map(({ id, icon: Icon, label }) => (
          <button role="tab" aria-selected={tab === id} class={`tab ${tab === id ? 'tab-on' : ''}`} onClick={() => select(id)}>
            <Icon size={18} aria-hidden="true" /> {t(label)}
          </button>
        ))}
      </nav>
      <div class="admin-main" role="tabpanel">
        {tab === 'users' && <UsersTab />}
        {tab === 'ai' && <ProviderTab />}
        {tab === 'usage' && <UsageTab />}
        {tab === 'server' && <ServerTab />}
      </div>
    </div>
  )
}

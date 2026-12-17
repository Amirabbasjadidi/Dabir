import { Languages, Monitor, Moon, Sun } from 'lucide-preact'
import { api } from '../api'
import { getState, setState, useStore, type Theme } from '../store'
import { useT } from '../ui'

/** Language and theme switches; saved to the profile when signed in. */
export function LangThemeBar() {
  const t = useT()
  const { lang, theme, user } = useStore()
  const save = (patch: Record<string, string>) => {
    if (getState().user) api('/api/me', { method: 'PATCH', body: patch }).then((u) => setState({ user: u })).catch(() => {})
  }
  const nextTheme: Record<Theme, Theme> = { system: 'light', light: 'dark', dark: 'system' }
  const ThemeIcon = theme === 'light' ? Sun : theme === 'dark' ? Moon : Monitor
  const themeLabel = t(theme === 'light' ? 'themeLight' : theme === 'dark' ? 'themeDark' : 'themeSystem')
  return (
    <div class="prefbar">
      <button class="icon-btn" aria-label={`${t('language')}: ${lang === 'fa' ? 'English' : 'فارسی'}`} onClick={() => {
        const l = lang === 'fa' ? 'en' : 'fa'
        const calendar = l === 'fa' ? 'jalali' : 'gregorian'
        setState(user ? { user: { ...user, lang: l, calendar } } : { lang: l, calendar })
        save({ lang: l, calendar })
      }}>
        <Languages size={20} aria-hidden="true" /><span class="prefbar-text">{lang === 'fa' ? 'EN' : 'فا'}</span>
      </button>
      <button class="icon-btn" aria-label={`${t('theme')}: ${themeLabel}`} title={themeLabel} onClick={() => {
        const th = nextTheme[theme]
        setState(user ? { user: { ...user, theme: th } } : { theme: th })
        save({ theme: th })
      }}>
        <ThemeIcon size={20} aria-hidden="true" />
      </button>
    </div>
  )
}

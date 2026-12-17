// Tiny global store: signed-in user, token and display preferences. Persisted in localStorage.
import { useEffect, useState } from 'preact/hooks'
import type { Calendar, Lang } from './i18n'

export type Theme = 'system' | 'light' | 'dark'
export interface User {
  id: number; username: string; display_name: string; is_admin: boolean; must_change_password: boolean
  lang: Lang; calendar: Calendar; theme: Theme; tone: string; timezone: string; vocabulary: string[]
  morning_time: string; evening_time: string; disabled: boolean
}
interface State { token: string | null; user: User | null; lang: Lang; theme: Theme; calendar: Calendar }

const ls = typeof localStorage !== 'undefined' ? localStorage : undefined
const initialLang = (ls?.getItem('dabir.lang') as Lang) || 'fa'
let state: State = {
  token: ls?.getItem('dabir.token') ?? null,
  user: null,
  lang: initialLang,
  theme: (ls?.getItem('dabir.theme') as Theme) || 'system',
  calendar: (ls?.getItem('dabir.calendar') as Calendar) || (initialLang === 'fa' ? 'jalali' : 'gregorian'),
}
const listeners = new Set<() => void>()

export function getState(): State { return state }

export function setState(patch: Partial<State>) {
  state = { ...state, ...patch }
  if (patch.user) {
    state.lang = patch.user.lang
    state.theme = patch.user.theme
    state.calendar = patch.user.calendar
  }
  if (ls) {
    state.token ? ls.setItem('dabir.token', state.token) : ls.removeItem('dabir.token')
    ls.setItem('dabir.lang', state.lang)
    ls.setItem('dabir.theme', state.theme)
    ls.setItem('dabir.calendar', state.calendar)
  }
  applyDocument()
  listeners.forEach((l) => l())
}

export function applyDocument() {
  if (typeof document === 'undefined') return
  const el = document.documentElement
  el.lang = state.lang
  el.dir = state.lang === 'fa' ? 'rtl' : 'ltr'
  if (state.theme === 'system') el.removeAttribute('data-theme')
  else el.dataset.theme = state.theme
}

export function useStore(): State {
  const [, force] = useState(0)
  useEffect(() => {
    const l = () => force((n) => n + 1)
    listeners.add(l)
    return () => { listeners.delete(l) }
  }, [])
  return state
}

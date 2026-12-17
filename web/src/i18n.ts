// Language, direction, digits and calendar. Jalali comes from Intl ("-u-ca-persian"), no extra library.
export type Lang = 'fa' | 'en'
export type Calendar = 'jalali' | 'gregorian'

export function dir(lang: Lang): 'rtl' | 'ltr' {
  return lang === 'fa' ? 'rtl' : 'ltr'
}

function locale(lang: Lang, cal: Calendar): string {
  const base = lang === 'fa' ? 'fa-IR' : 'en-US'
  return `${base}-u-ca-${cal === 'jalali' ? 'persian' : 'gregory'}-nu-${lang === 'fa' ? 'arabext' : 'latn'}`
}

/** "2026-12-17" (a local date) → "۲۶ آذر ۱۴۰۵" or "Dec 17, 2026". */
export function formatDate(iso: string, lang: Lang, cal: Calendar, withWeekday = false): string {
  const [y, m, d] = iso.split('-').map(Number)
  const date = new Date(Date.UTC(y, m - 1, d, 12))
  const text = new Intl.DateTimeFormat(locale(lang, cal), { timeZone: 'UTC', day: 'numeric', month: 'long', year: 'numeric' }).format(date)
  if (!withWeekday) return text
  // Intl puts the Persian weekday after the year ("۱۴۰۵ آذر ۲۷, جمعه"); spell it out in reading order instead.
  const weekday = new Intl.DateTimeFormat(locale(lang, cal), { timeZone: 'UTC', weekday: 'long' }).format(date)
  return lang === 'fa' ? `${weekday} ${text}` : `${weekday}, ${text}`
}

export function digits(s: string | number, lang: Lang): string {
  return lang === 'fa' ? String(s).replace(/\d/g, (c) => '۰۱۲۳۴۵۶۷۸۹'[+c]) : String(s)
}

export function defaultCalendar(lang: Lang): Calendar {
  return lang === 'fa' ? 'jalali' : 'gregorian'
}

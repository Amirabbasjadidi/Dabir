import { ChevronLeft, ChevronRight } from 'lucide-preact'
import { useState } from 'preact/hooks'
import { digits, formatDate, type Calendar, type Lang } from '../i18n'
import { addDays, fromJalali, jalaliMonthLength, msOf, toJalali } from '../jalali'
import { useT } from '../ui'

const FA_MONTHS = ['فروردین', 'اردیبهشت', 'خرداد', 'تیر', 'مرداد', 'شهریور', 'مهر', 'آبان', 'آذر', 'دی', 'بهمن', 'اسفند']
const EN_J_MONTHS = ['Farvardin', 'Ordibehesht', 'Khordad', 'Tir', 'Mordad', 'Shahrivar', 'Mehr', 'Aban', 'Azar', 'Dey', 'Bahman', 'Esfand']

/** A month of days for the chosen calendar: [first day ISO, number of days, title]. */
function month(cal: Calendar, lang: Lang, y: number, m: number): [string, number, string] {
  if (cal === 'jalali') return [fromJalali(y, m, 1), jalaliMonthLength(y, m), `${(lang === 'fa' ? FA_MONTHS : EN_J_MONTHS)[m - 1]} ${digits(y, lang)}`]
  const first = `${y}-${String(m).padStart(2, '0')}-01`
  const len = new Date(Date.UTC(y, m, 0)).getUTCDate()
  const title = new Intl.DateTimeFormat(lang === 'fa' ? 'fa-IR-u-ca-gregory-nu-arabext' : 'en-US', { month: 'long', year: 'numeric', timeZone: 'UTC' })
    .format(new Date(first + 'T12:00:00Z'))
  return [first, len, title]
}

/** Month grid: weeks start on Saturday for Persian, Monday for English. Days are buttons with full-date labels. */
export function DatePicker({ value, today, lang, cal, onPick }: { value: string | null; today: string; lang: Lang; cal: Calendar; onPick: (iso: string) => void }) {
  const t = useT()
  const start = value || today
  const init = cal === 'jalali' ? toJalali(start).slice(0, 2) : start.split('-').slice(0, 2).map(Number)
  const [[y, m], setYm] = useState<number[]>(init)
  const shift = (n: number) => { let mm = m + n, yy = y; if (mm < 1) { mm = 12; yy-- } if (mm > 12) { mm = 1; yy++ } setYm([yy, mm]) }
  const [first, len, title] = month(cal, lang, y, m)
  const dow = new Date(msOf(first)).getUTCDay() // 0 = Sunday
  const lead = lang === 'fa' ? (dow + 1) % 7 : (dow + 6) % 7
  const weekdays = lang === 'fa' ? ['ش', 'ی', 'د', 'س', 'چ', 'پ', 'ج'] : ['Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa', 'Su']
  const Prev = lang === 'fa' ? ChevronRight : ChevronLeft
  const Next = lang === 'fa' ? ChevronLeft : ChevronRight
  return (
    <div class="datepicker">
      <div class="datepicker-head">
        <button type="button" class="icon-btn" aria-label={t('prevMonth')} onClick={() => shift(-1)}><Prev size={20} aria-hidden="true" /></button>
        <strong aria-live="polite">{title}</strong>
        <button type="button" class="icon-btn" aria-label={t('nextMonth')} onClick={() => shift(1)}><Next size={20} aria-hidden="true" /></button>
      </div>
      <div class="datepicker-grid" role="grid">
        {weekdays.map((w) => <span class="datepicker-dow" aria-hidden="true">{w}</span>)}
        {Array.from({ length: lead }, () => <span />)}
        {Array.from({ length: len }, (_, i) => {
          const iso = addDays(first, i)
          return (
            <button type="button" class={`datepicker-day${iso === value ? ' selected' : ''}${iso === today ? ' today' : ''}`}
              aria-label={formatDate(iso, lang, cal, true)} aria-pressed={iso === value} onClick={() => onPick(iso)}>
              {digits(i + 1, lang)}
            </button>
          )
        })}
      </div>
    </div>
  )
}

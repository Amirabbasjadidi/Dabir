import { describe, expect, it } from 'vitest'
import { addDays, fromJalali, jalaliMonthLength, toJalali } from './jalali'

describe('jalali', () => {
  it('known dates', () => {
    expect(toJalali('2026-12-17')).toEqual([1405, 9, 26])
    expect(toJalali('2025-03-21')).toEqual([1404, 1, 1])
    expect(fromJalali(1403, 12, 30)).toBe('2025-03-20') // 1403 is leap
    expect(jalaliMonthLength(1403, 12)).toBe(30)
    expect(jalaliMonthLength(1404, 12)).toBe(29)
  })
  it('round-trips every day 2000–2040 and agrees with Intl', () => {
    const fmt = new Intl.DateTimeFormat('en-US-u-ca-persian', { timeZone: 'UTC', year: 'numeric', month: 'numeric', day: 'numeric' })
    for (let d = '2000-01-01'; d < '2040-12-31'; d = addDays(d, 1)) {
      const [jy, jm, jd] = toJalali(d)
      expect(fromJalali(jy, jm, jd)).toBe(d)
      if (d.endsWith('-01')) {
        const p = Object.fromEntries(fmt.formatToParts(new Date(d + 'T12:00:00Z')).map((x) => [x.type, x.value]))
        expect([+p.year.replace(/\D/g, ''), +p.month, +p.day]).toEqual([jy, jm, jd])
      }
    }
  })
})

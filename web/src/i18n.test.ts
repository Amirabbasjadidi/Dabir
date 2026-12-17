import { describe, expect, it } from 'vitest'
import { digits, dir, formatDate } from './i18n'

describe('i18n', () => {
  it('uses RTL for Persian', () => {
    expect(dir('fa')).toBe('rtl')
    expect(dir('en')).toBe('ltr')
  })
  it('shows Persian digits', () => {
    expect(digits('12:30', 'fa')).toBe('۱۲:۳۰')
    expect(digits('12:30', 'en')).toBe('12:30')
  })
  it('formats Jalali dates', () => {
    // 2026-03-21 is 1 Farvardin 1405
    expect(formatDate('2026-03-21', 'fa', 'jalali')).toContain('فروردین')
    expect(formatDate('2026-03-21', 'fa', 'jalali')).toContain('۱۴۰۵')
    expect(formatDate('2026-03-21', 'en', 'gregorian')).toBe('March 21, 2026')
    expect(formatDate('2026-12-18', 'fa', 'jalali', true)).toBe('جمعه ۲۷ آذر ۱۴۰۵')
    expect(formatDate('2026-12-18', 'en', 'gregorian', true)).toBe('Friday, December 18, 2026')
  })
})

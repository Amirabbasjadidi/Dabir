// Jalali (Persian) calendar math, ported from jalaali-js (MIT) like the server's dates.py and Android's Jalali.kt.
// Display uses Intl; this is for the month-grid date picker.
const BREAKS = [-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178]
const div = (a: number, b: number) => Math.trunc(a / b)
const mod = (a: number, b: number) => a - div(a, b) * b

function jalCal(jy: number): { leap: number; gy: number; march: number } {
  const gy = jy + 621
  let leapJ = -14, jp = BREAKS[0], jump = 0
  for (let i = 1; i < BREAKS.length; i++) {
    const jm = BREAKS[i]
    jump = jm - jp
    if (jy < jm) break
    leapJ += div(jump, 33) * 8 + div(mod(jump, 33), 4)
    jp = jm
  }
  let n = jy - jp
  leapJ += div(n, 33) * 8 + div(mod(n, 33) + 3, 4)
  if (mod(jump, 33) === 4 && jump - n === 4) leapJ += 1
  const leapG = div(gy, 4) - div((div(gy, 100) + 1) * 3, 4) - 150
  const march = 20 + leapJ - leapG
  if (jump - n < 6) n = n - jump + div(jump + 4, 33) * 33
  let leap = mod(mod(n + 1, 33) - 1, 4)
  if (leap === -1) leap = 4
  return { leap, gy, march }
}

const DAY = 86400000
const utc = (y: number, m: number, d: number) => Date.UTC(y, m - 1, d)
export const isoOf = (ms: number) => new Date(ms).toISOString().slice(0, 10)
export const msOf = (iso: string) => { const [y, m, d] = iso.split('-').map(Number); return utc(y, m, d) }
export const addDays = (iso: string, n: number) => isoOf(msOf(iso) + n * DAY)

export function toJalali(iso: string): [number, number, number] {
  const [gy] = iso.split('-').map(Number)
  let jy = gy - 621
  const { leap, march } = jalCal(jy)
  let k = Math.round((msOf(iso) - utc(gy, 3, march)) / DAY)
  if (k >= 0) {
    if (k <= 185) return [jy, 1 + div(k, 31), mod(k, 31) + 1]
    k -= 186
  } else {
    jy -= 1
    k += 179
    if (leap === 1) k += 1
  }
  return [jy, 7 + div(k, 30), mod(k, 30) + 1]
}

export function fromJalali(jy: number, jm: number, jd: number): string {
  const { gy, march } = jalCal(jy)
  return isoOf(utc(gy, 3, march) + ((jm - 1) * 31 - div(jm, 7) * (jm - 7) + jd - 1) * DAY)
}

export function jalaliMonthLength(jy: number, jm: number): number {
  return jm <= 6 ? 31 : jm <= 11 ? 30 : jalCal(jy).leap === 0 ? 30 : 29
}

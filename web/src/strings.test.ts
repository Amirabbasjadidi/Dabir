import { expect, it } from 'vitest'
import { strings } from './strings'

it('has every string in both languages', () => {
  expect(Object.keys(strings.en).sort()).toEqual(Object.keys(strings.fa).sort())
  for (const lang of ['fa', 'en'] as const) for (const [k, v] of Object.entries(strings[lang])) expect(v, `${lang}.${k}`).not.toBe('')
})

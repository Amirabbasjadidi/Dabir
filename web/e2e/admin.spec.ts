import { expect, test } from '@playwright/test'
import { signIn } from './helpers'

test('admin signs in, adds a user and shows an unscaled pairing QR', async ({ page }, info) => {
  await signIn(page, 'admin', 'AdminPass1234')
  await page.goto('/admin')
  await expect(page.locator('html')).toHaveAttribute('dir', 'rtl')
  await page.getByRole('button', { name: 'افزودن کاربر' }).click()
  const name = `${info.project.name}${Math.random().toString(36).slice(2, 8)}`
  await page.getByRole('dialog').getByLabel('نام کاربری').fill(name)
  await page.getByRole('dialog').getByRole('button', { name: 'افزودن' }).click()
  await expect(page.getByText(/رمز موقت/)).toBeVisible()
  const row = page.getByTestId(`user-${name}`)
  await row.getByRole('button', { name: 'جفت کردن دستگاه' }).click()
  const qr = page.getByTestId('pair-qr').locator('svg')
  await expect(qr).toBeVisible()
  // Rendered at its own integer size: the CSS box equals the SVG's width attribute.
  const attr = Number(await qr.getAttribute('width'))
  const box = await qr.boundingBox()
  expect(Math.round(box!.width)).toBe(attr)
  expect(attr % 6).toBe(0)
  await expect(page.getByTestId('pair-code')).toHaveText(/^[A-Z2-9]{5}-[A-Z2-9]{5}$/)
})

test('AI provider test connection against the mock', async ({ page }) => {
  await signIn(page, 'admin', 'AdminPass1234')
  await page.goto('/admin#ai')
  await page.getByRole('button', { name: 'آزمایش اتصال' }).click()
  await expect(page.getByText(/اتصال برقرار است/)).toBeVisible()
})

test('non-admin cannot open the admin panel', async ({ page }) => {
  await signIn(page, 'sara', 'SaraPass1234')
  await page.goto('/admin')
  // The user app shows instead (its own task tabs), with none of the admin panel's tabs.
  await expect(page.getByRole('tab', { name: /امروز/ })).toBeVisible()
  await expect(page.getByRole('tab', { name: /کاربران|هوش مصنوعی|مصرف/ })).toHaveCount(0)
})

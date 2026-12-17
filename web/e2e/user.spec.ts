import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { signIn } from './helpers'

/** A fresh user per test (the desktop and iPhone projects run side by side). */
async function newUser(request: APIRequestContext, prefix: string) {
  const admin = await (await request.post('/api/auth/login', { data: { username: 'admin', password: 'AdminPass1234' } })).json()
  const username = `${prefix}${Math.random().toString(36).slice(2, 8)}`
  const r = await request.post('/api/admin/users', { data: { username, password: 'UserPass12345' }, headers: { Authorization: `Bearer ${admin.token}` } })
  expect(r.ok()).toBeTruthy()
  const token = (await (await request.post('/api/auth/login', { data: { username, password: 'UserPass12345' } })).json()).token
  return { username, token }
}

async function serverTitles(request: APIRequestContext, token: string) {
  const r = await request.get('/api/tasks?view=all', { headers: { Authorization: `Bearer ${token}` } })
  return ((await r.json()) as { title: string }[]).map((t) => t.title)
}

async function command(page: Page, text: string) {
  await page.getByRole('textbox', { name: /بنویسید|Type/ }).fill(text)
  await page.getByRole('button', { name: /فرستادن|Send/ }).click()
}

test('adds by text, by hand, ticks off and undoes', async ({ page, request }) => {
  const u = await newUser(request, 'web')
  await signIn(page, u.username, 'UserPass12345')
  await command(page, 'add Call Mina tomorrow at 9')
  await expect(page.getByRole('status').filter({ hasText: 'Call Mina' })).toBeVisible()
  await page.getByRole('tab', { name: /فردا/ }).click()
  await expect(page.getByRole('button', { name: /Call Mina/ })).toBeVisible()

  await page.getByRole('button', { name: 'کار تازه' }).click()
  await page.getByLabel('عنوان').fill('Buy bread')
  await page.getByRole('button', { name: 'ذخیره' }).click()
  const tick = page.getByRole('checkbox', { name: /Buy bread/ })
  await tick.click()
  await expect(page.getByRole('status').filter({ hasText: 'Buy bread' })).toBeVisible()
  await page.getByRole('button', { name: 'برگرداندن' }).click()
  await expect(page.getByRole('checkbox', { name: /Buy bread/ })).toHaveAttribute('aria-checked', 'false')
  await expect.poll(() => serverTitles(request, u.token)).toEqual(expect.arrayContaining(['Call Mina', 'Buy bread']))
})

test('works offline and syncs when back online', async ({ page, request, context }) => {
  const u = await newUser(request, 'off')
  await signIn(page, u.username, 'UserPass12345')
  await context.setOffline(true)
  await page.getByRole('button', { name: 'کار تازه' }).click()
  await page.getByLabel('عنوان').fill('Written offline')
  await page.getByRole('button', { name: 'ذخیره' }).click()
  await expect(page.getByRole('button', { name: /Written offline/ })).toBeVisible()
  await expect(page.getByRole('button', { name: /منتظر همگام‌سازی/ })).toBeVisible()
  expect(await serverTitles(request, u.token)).not.toContain('Written offline')
  await context.setOffline(false)
  await expect.poll(() => serverTitles(request, u.token), { timeout: 15_000 }).toContain('Written offline')
  // Still there after a reload (kept in the browser), and gone after signing out (shared browsers keep nothing).
  await page.reload()
  await expect(page.getByRole('button', { name: /Written offline/ })).toBeVisible()
  await page.getByRole('button', { name: 'تنظیمات' }).click()
  await page.getByRole('button', { name: 'خروج' }).click()
  await expect(page.getByLabel(/نام کاربری|Username/)).toBeVisible()
  expect(await page.evaluate(() => Object.keys(localStorage).filter((k) => k.startsWith('dabir.local.')))).toEqual([])
})

test('plain HTTP: no microphone, an audio file goes through the confirmation card', async ({ page, request }) => {
  await page.addInitScript(() => Object.defineProperty(window, 'isSecureContext', { get: () => false }))
  const u = await newUser(request, 'http')
  await signIn(page, u.username, 'UserPass12345')
  await expect(page.getByRole('button', { name: /نگه دارید/ })).toHaveCount(0)
  await page.getByTestId('audio-file').setInputFiles({ name: 'note.m4a', mimeType: 'audio/mp4', buffer: Buffer.from('....DABIR-TRANSCRIPT:اضافه کن نان بخر') })
  const dialog = page.getByRole('dialog', { name: 'تأیید کارها' })
  await expect(dialog.getByLabel('متن گفته‌شده')).toHaveValue('اضافه کن نان بخر')
  await expect(dialog.getByRole('checkbox')).toHaveCount(1)
  expect(await serverTitles(request, u.token)).not.toContain('نان بخر') // nothing saved before confirming
  await dialog.getByRole('button', { name: 'اعمال' }).click()
  await expect.poll(() => serverTitles(request, u.token)).toContain('نان بخر')
  await page.getByRole('tab', { name: /یه روزی/ }).click() // no date: Someday
  await expect(page.getByRole('button', { name: /نان بخر/ })).toBeVisible()
})

test('secure context: microphone button and an installable app with a service worker', async ({ page, request }) => {
  const u = await newUser(request, 'pwa')
  await signIn(page, u.username, 'UserPass12345')
  await expect(page.getByRole('button', { name: 'برای حرف زدن نگه دارید' })).toBeVisible()
  expect((await request.get('/manifest.webmanifest')).headers()['content-type']).toContain('manifest+json')
  const scope = await page.evaluate(async () => (await navigator.serviceWorker.ready).scope)
  expect(scope).toMatch(/\/$/)
})

test('evening review moves unfinished tasks to tomorrow; weekly report counts what was done', async ({ page, request }) => {
  const u = await newUser(request, 'eve')
  const h = { Authorization: `Bearer ${u.token}` }
  const today = new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Tehran' })
  await request.post('/api/tasks', { data: { title: 'Left for later', due_date: today }, headers: h })
  const done = await (await request.post('/api/tasks', { data: { title: 'Finished', due_date: today }, headers: h })).json()
  await request.patch(`/api/tasks/${done.task.id}`, { data: { done: true }, headers: h })
  await signIn(page, u.username, 'UserPass12345')

  await page.getByRole('button', { name: 'مرور شب' }).click()
  const card = page.getByRole('dialog', { name: 'مرور شب' })
  await expect(card).toContainText('Left for later')
  await card.getByRole('button', { name: 'انتقال به فردا' }).click()
  await expect(page.getByRole('status').filter({ hasText: 'به فردا رفت' })).toBeVisible()
  await page.getByRole('tab', { name: /فردا/ }).click()
  await expect(page.getByRole('button', { name: /Left for later/ })).toBeVisible()

  await page.getByRole('button', { name: 'گزارش هفته' }).click()
  await expect(page.getByRole('dialog', { name: 'گزارش هفته' })).toContainText('۱ کار انجام شد')
})

test('notifications: honest message without HTTPS, a switch with it', async ({ page, request }) => {
  // Headless Chromium reports notifications as denied whatever is granted; act like a browser that has not asked yet.
  await page.addInitScript(() => Object.defineProperty(Notification, 'permission', { get: () => 'default' }))
  const u = await newUser(request, 'push')
  await signIn(page, u.username, 'UserPass12345')
  await page.getByRole('button', { name: 'تنظیمات' }).click()
  await expect(page.getByRole('button', { name: 'روشن کردن اعلان‌ها' })).toBeVisible()
  await page.addInitScript(() => Object.defineProperty(window, 'isSecureContext', { get: () => false }))
  await page.reload()
  await expect(page.getByText(/اعلان وب فقط با HTTPS/)).toBeVisible()
})

test('notebook photo: lines shown editable, tasks proposed, applied only on confirm', async ({ page, request }) => {
  const u = await newUser(request, 'photo')
  await signIn(page, u.username, 'UserPass12345')
  // The browser shrinks photos to JPEG; this tiny PNG carries the "handwriting" the mock vision model reads.
  await page.evaluate(() => { (window as any).createImageBitmap = () => Promise.reject(new Error('keep original')) })
  await page.getByTestId('photo-file').setInputFiles('e2e/fixtures/notebook.png')
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByRole('textbox')).toHaveValue('Call Kian tomorrow at 10\nBuy milk')
  await expect(dialog.getByRole('checkbox').first()).toBeChecked()
  await dialog.getByRole('button', { name: 'اعمال' }).click()
  await expect(page.getByRole('status').filter({ hasText: 'تغییر اعمال شد' })).toBeVisible()
})

test('think with me keeps the conversation', async ({ page, request }) => {
  const u = await newUser(request, 'think')
  await signIn(page, u.username, 'UserPass12345')
  await page.getByRole('button', { name: 'با هم فکر کنیم' }).click()
  const box = page.getByRole('textbox', { name: 'بنویس…' })
  await box.fill('این هفته روی چی تمرکز کنم؟')
  await box.press('Enter')
  const log = page.getByRole('log')
  await expect(log.locator('.bubble.user')).toHaveText('این هفته روی چی تمرکز کنم؟')
  await expect(log.locator('.bubble.assistant:not(.muted)')).toHaveCount(1)
  await page.reload()
  await expect(log.locator('.bubble.user')).toHaveText('این هفته روی چی تمرکز کنم؟') // resumed from the server
})

import { expect, type Page } from '@playwright/test'

export async function signIn(page: Page, username: string, password: string) {
  await page.goto('/')
  await page.getByLabel(/نام کاربری|Username/).fill(username)
  await page.getByLabel(/رمز عبور|Password/).fill(password)
  await page.getByRole('button', { name: /ورود|Sign in/ }).click()
  await expect(page.getByLabel(/نام کاربری|Username/)).toHaveCount(0)
}

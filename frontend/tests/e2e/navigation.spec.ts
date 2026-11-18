import { expect, test } from '@playwright/test'

test.beforeEach(async ({ page }) => {
  await page.route('**/api/auth/me', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({ username: 'admin' }),
    })
  })
})

test('shows all five sidebar areas', async ({ page }) => {
  await page.goto('/')
  const nav = page.getByRole('navigation', { name: 'Main navigation' })
  await expect(nav.getByRole('link', { name: 'Dashboard' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Images' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Vulnerabilities' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Repositories' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Scheduled Scans' })).toBeVisible()
})

import { expect, test } from '@playwright/test'

test.beforeEach(async ({ page }) => {
  await page.route('**/api/**', async (route) => {
    const path = new URL(route.request().url()).pathname
    const body = path === '/api/auth/me'
      ? { username: 'admin' }
      : path === '/api/dashboard'
        ? {
            activeImages: 0,
            openFindings: 0,
            criticalOpenFindings: 0,
            scansLast24Hours: 0,
            findingsBySeverity: {},
            recentJobs: [],
          }
        : []
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(body),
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

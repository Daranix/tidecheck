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
            charts: {
              severity: { total: 0, slices: [] },
              scanStatus: { total: 0, successRate: 0, slices: [] },
              scannerActivity: [],
            },
          }
        : []
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(body),
    })
  })
})

test('shows all five sidebar areas on desktop', async ({ page }) => {
  await page.goto('/')
  const nav = page.getByRole('navigation', { name: 'Main navigation' })
  await expect(nav.getByRole('link', { name: 'Dashboard' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Images' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Vulnerabilities' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Repositories' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Scheduled Scans' })).toBeVisible()
})

test('opens mobile navigation drawer without horizontal overflow', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/')

  const menuButton = page.getByRole('button', { name: 'Open navigation menu' })
  await expect(menuButton).toBeVisible()

  const hasOverflow = await page.evaluate(
    () => document.documentElement.scrollWidth > document.documentElement.clientWidth,
  )
  expect(hasOverflow).toBe(false)

  await menuButton.click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByRole('link', { name: 'Images' })).toBeVisible()
  await dialog.getByRole('link', { name: 'Images' }).click()
  await expect(page).toHaveURL(/\/images$/)
})

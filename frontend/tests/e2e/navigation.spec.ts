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
  await expect(nav.getByRole('link', { name: 'Container Registries' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Code Repositories' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Scheduled Scans' })).toBeVisible()
})

test('registry names are real links with native link behavior', async ({ page }) => {
  await page.route('**/api/registries**', async (route) => {
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        items: [{
          id: '7',
          name: 'Acme Registry',
          url: 'https://registry.acme.test',
          registryType: 'DOCKER_HUB',
          credentialFingerprint: null,
          createdAt: '2026-11-29T12:00:00Z',
        }],
        totalItems: 1,
        totalPages: 1,
        page: 1,
        size: 100,
      }),
    })
  })

  await page.goto('/registries')
  const repositoryLink = page.getByRole('link', { name: 'Acme Registry' })
  await expect(repositoryLink).toHaveAttribute('href', '/registries/7')
  await expect(repositoryLink).toHaveCSS('cursor', 'pointer')
})

test('collapses the desktop sidebar and remembers the preference', async ({ page }) => {
  await page.goto('/')

  const nav = page.getByRole('navigation', { name: 'Main navigation' })
  await page.getByRole('button', { name: 'Collapse sidebar' }).click()
  const dashboardLink = nav.getByRole('link', { name: 'Dashboard' })
  await expect(dashboardLink).toHaveAttribute('aria-label', 'Dashboard')
  await expect(dashboardLink).toHaveCSS('cursor', 'pointer')
  await dashboardLink.hover()
  const tooltip = page.getByRole('tooltip')
  await expect(tooltip).toContainText('Dashboard')
  const [linkBox, tooltipBox] = await Promise.all([
    dashboardLink.boundingBox(),
    tooltip.boundingBox(),
  ])
  expect(linkBox).not.toBeNull()
  expect(tooltipBox).not.toBeNull()
  expect(tooltipBox!.x).toBeGreaterThanOrEqual(linkBox!.x + linkBox!.width)
  await expect(page.getByRole('button', { name: 'Expand sidebar' })).toBeVisible()

  await page.reload()
  await expect(page.getByRole('button', { name: 'Expand sidebar' })).toBeVisible()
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

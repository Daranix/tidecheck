import { expect, test, type Page } from '@playwright/test'

const json = (body: unknown, status = 200) => ({
  status,
  contentType: 'application/json',
  body: JSON.stringify(body),
})

interface Fixtures {
  images?: unknown[]
  repositories?: unknown[]
  schedules?: unknown[]
  findings?: unknown[]
}

async function stubApi(page: Page, fixtures: Fixtures = {}): Promise<void> {
  const images = [...(fixtures.images ?? [])]
  const repositories = [...(fixtures.repositories ?? [])]
  const schedules = [...(fixtures.schedules ?? [])]
  const findings = [...(fixtures.findings ?? [])]

  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/api/, '')
    const method = request.method()

    if (path === '/auth/me') return route.fulfill(json({ username: 'admin' }))
    if (path === '/auth/login') return route.fulfill(json({ username: 'admin' }))
    if (path === '/auth/logout') return route.fulfill(json({}, 204))
    if (path === '/dashboard') {
      return route.fulfill(json({
        activeImages: images.length,
        openFindings: findings.length,
        criticalOpenFindings: 0,
        scansLast24Hours: 1,
        findingsBySeverity: { HIGH: findings.length },
        recentJobs: [],
      }))
    }
    if (path === '/images' && method === 'GET') return route.fulfill(json(images))
    if (path === '/images' && method === 'POST') {
      const body = request.postDataJSON() as { reference: string; architecture: string }
      const created = {
        id: images.length + 1,
        reference: body.reference,
        digest: null,
        sourceType: 'REGISTRY',
        architecture: body.architecture,
        sizeBytes: null,
        status: 'ACTIVE',
        createdAt: '2026-11-18T10:00:00Z',
      }
      images.push(created)
      return route.fulfill(json(created))
    }
    if (path.startsWith('/images/') && method === 'DELETE') {
      const id = Number(path.split('/').pop())
      images.splice(images.findIndex((item) => (item as { id: number }).id === id), 1)
      return route.fulfill(json({}, 204))
    }
    if (path === '/repositories' && method === 'GET') return route.fulfill(json(repositories))
    if (path === '/repositories/types' && method === 'GET') {
      return route.fulfill(json(['DOCKER_HUB', 'GHCR', 'GITLAB', 'GITEA', 'GENERIC', 'NEXUS3', 'AZURE', 'GAR']))
    }
    if (path === '/repositories' && method === 'POST') {
      const body = request.postDataJSON() as { name: string; url: string; repositoryType: string }
      const created = {
        id: repositories.length + 1,
        name: body.name,
        url: body.url,
        repositoryType: body.repositoryType,
        credentialFingerprint: 'fp-e2e',
        createdAt: '2026-11-18T10:00:00Z',
      }
      repositories.push(created)
      return route.fulfill(json(created))
    }
    if (path.endsWith('/validate') && method === 'POST') {
      return route.fulfill(json({ valid: true, message: 'reachable', credentialFingerprint: 'fp-e2e' }))
    }
    if (path.startsWith('/repositories/') && method === 'DELETE') {
      const id = Number(path.split('/')[2])
      repositories.splice(repositories.findIndex((item) => (item as { id: number }).id === id), 1)
      return route.fulfill(json({}, 204))
    }
    if (path === '/findings') return route.fulfill(json(findings))
    if (path.endsWith('/status') && method === 'PATCH') {
      const id = Number(path.split('/')[2])
      const finding = findings.find((item) => (item as { id: number }).id === id) as
        | { status: string }
        | undefined
      if (finding) finding.status = 'IGNORED'
      return route.fulfill(json({}, 204))
    }
    if (path === '/schedules' && method === 'GET') return route.fulfill(json(schedules))
    if (path === '/schedules' && method === 'POST') {
      const body = request.postDataJSON() as { name: string }
      const created = {
        id: schedules.length + 1,
        name: body.name,
        imageId: 1,
        cron: '0 3 * * *',
        scanners: ['trivy'],
        enabled: true,
        nextRunAt: null,
        lastRunAt: null,
      }
      schedules.push(created)
      return route.fulfill(json(created))
    }
    if (path.endsWith('/runs')) {
      return route.fulfill(json([{
        id: 99,
        imageId: 1,
        scheduleId: Number(path.split('/')[2]),
        status: 'COMPLETED',
        scanners: ['trivy'],
        triggeredBy: 'schedule',
        errorMessage: null,
        createdAt: '2026-11-18T10:00:00Z',
        startedAt: '2026-11-18T10:00:01Z',
        finishedAt: '2026-11-18T10:00:05Z',
      }]))
    }
    if (path === '/scans' && method === 'POST') return route.fulfill(json({ id: 100 }, 202))
    if (path.startsWith('/schedules/') && method === 'DELETE') {
      const id = Number(path.split('/')[2])
      schedules.splice(schedules.findIndex((item) => (item as { id: number }).id === id), 1)
      return route.fulfill(json({}, 204))
    }

    return route.fulfill(json({ error: `unexpected ${method} ${path}` }, 404))
  })
}

test('anonymous requests are denied and redirect to login', async ({ page }) => {
  await page.route('**/api/**', (route) => route.fulfill(json({ error: 'unauthorized' }, 401)))

  await page.goto('/images')

  await expect(page).toHaveURL(/\/login/)
})

test('image CRUD works across the Images area', async ({ page }) => {
  await stubApi(page)
  await page.goto('/images')
  await expect(page.getByText('No images yet. Register a reference to begin.')).toBeVisible()

  await page.getByLabel('Image reference').fill('registry.example.com/app:1.0')
  await page.getByLabel('Architecture').selectOption('arm64')
  await page.getByRole('button', { name: 'Register image' }).click()

  await expect(page.getByRole('cell', { name: 'registry.example.com/app:1.0' })).toBeVisible()
  await expect(page.getByRole('cell', { name: 'arm64' }).first()).toBeVisible()

  await page.getByRole('button', { name: 'Remove' }).click()
  await expect(page.getByText('No images yet. Register a reference to begin.')).toBeVisible()
})

test('repository validation and removal work', async ({ page }) => {
  await stubApi(page)
  await page.goto('/repositories')
  await page.getByLabel('Name').fill('internal')
  await page.getByLabel('Registry URL').fill('https://registry.example.com')
  await page.getByLabel('Type').selectOption('DOCKER_HUB')
  await page.getByRole('button', { name: 'Add repository' }).click()

  await expect(page.getByRole('cell', { name: 'internal' })).toBeVisible()
  await expect(page.getByRole('cell', { name: 'Docker Hub' })).toBeVisible()
  await expect(page.getByRole('cell', { name: 'fp-e2e' }).first()).toBeVisible()

  await page.getByRole('button', { name: 'Validate' }).click()
  await page.getByRole('button', { name: 'Remove' }).click()
  await expect(page.getByText('No repositories configured yet.')).toBeVisible()
})

test('triage changes a finding status', async ({ page }) => {
  await stubApi(page, {
    findings: [{
      id: 5,
      scanJobId: 1,
      scanner: 'trivy',
      vulnId: 'CVE-2026-0001',
      severity: 'HIGH',
      component: 'openssl',
      version: '3.0.1',
      detail: 'example',
      status: 'OPEN',
      createdAt: '2026-11-18T10:00:00Z',
    }],
  })

  await page.goto('/vulnerabilities')
  await expect(page.getByRole('cell', { name: 'CVE-2026-0001' })).toBeVisible()

  await page.locator('tbody select').selectOption('IGNORED')

  await expect(page.locator('tbody select')).toHaveValue('IGNORED')
})

test('schedule creation, run history and removal work', async ({ page }) => {
  await stubApi(page)
  await page.goto('/scheduled-scans')
  await expect(page.getByText('No schedules configured yet.')).toBeVisible()

  await page.getByLabel('Name').fill('nightly')
  await page.getByLabel('Image ID').fill('1')
  await page.getByRole('button', { name: 'Create schedule' }).click()

  await expect(page.getByRole('cell', { name: 'nightly' })).toBeVisible()

  await page.getByRole('button', { name: 'Runs' }).click()
  await expect(page.getByText('Selected schedule runs')).toBeVisible()
  await expect(page.getByText('#99 — image 1')).toBeVisible()

  await page.getByRole('button', { name: 'Run now' }).click()
  await page.getByRole('button', { name: 'Remove' }).click()
  await expect(page.getByText('No schedules configured yet.')).toBeVisible()
})

test('language changes propagate to the UI and persist across reloads', async ({ page }) => {
  await stubApi(page)
  await page.goto('/')

  await expect(page.getByRole('navigation', { name: 'Main navigation' })).toBeVisible()
  await page.getByLabel('Language').selectOption('es')

  const nav = page.getByRole('navigation', { name: 'Navegación principal' })
  await expect(nav.getByRole('link', { name: 'Panel' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Scans programados' })).toBeVisible()

  await page.reload()
  await expect(page.getByRole('link', { name: 'Panel' })).toBeVisible()
  await expect(page.getByRole('combobox', { name: 'Idioma' })).toHaveValue('es')
})

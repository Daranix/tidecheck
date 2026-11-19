import { expect, test, type Locator, type Page } from '@playwright/test'

const json = (body: unknown, status = 200) => ({
  status,
  contentType: 'application/json',
  body: JSON.stringify(body),
})

interface Fixtures {
  images?: Array<Record<string, unknown>>
  repositories?: Array<Record<string, unknown>>
  schedules?: Array<Record<string, unknown>>
  findings?: Array<Record<string, unknown>>
  scanOverview?: Array<Record<string, unknown>>
  scanHistory?: Array<Record<string, unknown>>
}

async function selectOption(
  container: Page | Locator,
  page: Page,
  accessibleName: string,
  optionText: string,
): Promise<void> {
  await container.getByRole('combobox', { name: accessibleName }).click()
  await page.getByRole('option', { name: optionText, exact: true }).click()
}

async function stubApi(page: Page, fixtures: Fixtures = {}): Promise<void> {
  const images = [...(fixtures.images ?? [])]
  const repositories = [...(fixtures.repositories ?? [])]
  const schedules = [...(fixtures.schedules ?? [])]
  const findings = [...(fixtures.findings ?? [])]
  const scanOverview = [...(fixtures.scanOverview ?? [])]
  const scanHistory = [...(fixtures.scanHistory ?? [])]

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
        findingsBySeverity: findings.length ? { HIGH: findings.length } : {},
        recentJobs: [],
      }))
    }
    if (path === '/images' && method === 'GET') return route.fulfill(json(images))
    if (path === '/images' && method === 'POST') {
      const body = request.postDataJSON() as { reference: string; architecture: string }
      const created = {
        id: images.length + 1,
        reference: body.reference,
        digest: 'sha256:abcdef1234567890abcdef1234567890abcdef1234567890abcdef1234567890',
        sourceType: 'REGISTRY',
        architecture: body.architecture,
        sizeBytes: 10_485_760,
        status: 'ACTIVE',
        createdAt: '2026-11-18T10:00:00Z',
      }
      images.push(created)
      return route.fulfill(json(created))
    }
    if (path.startsWith('/images/') && method === 'DELETE') {
      const id = Number(path.split('/').pop())
      const index = images.findIndex((item) => Number(item.id) === id)
      if (index >= 0) images.splice(index, 1)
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
        credentialFingerprint: 'fp-e2e-12345678',
        createdAt: '2026-11-18T10:00:00Z',
      }
      repositories.push(created)
      return route.fulfill(json(created))
    }
    if (path.startsWith('/repositories/') && method === 'PUT') {
      const id = Number(path.split('/')[2])
      const body = request.postDataJSON() as { url: string; repositoryType: string }
      const target = repositories.find((item) => Number(item.id) === id)
      if (target) {
        target.url = body.url
        target.repositoryType = body.repositoryType
      }
      return route.fulfill(json(target ?? {}))
    }
    if (path.endsWith('/validate') && method === 'POST') {
      return route.fulfill(json({ valid: true, message: 'reachable', credentialFingerprint: 'fp-e2e-12345678' }))
    }
    if (path.startsWith('/repositories/') && method === 'DELETE') {
      const id = Number(path.split('/')[2])
      const index = repositories.findIndex((item) => Number(item.id) === id)
      if (index >= 0) repositories.splice(index, 1)
      return route.fulfill(json({}, 204))
    }
    if (path === '/findings') return route.fulfill(json(findings))
    if (path.endsWith('/status') && method === 'PATCH') {
      const id = Number(path.split('/')[2])
      const body = request.postDataJSON() as { status: string }
      const finding = findings.find((item) => Number(item.id) === id)
      if (finding) finding.status = body.status
      return route.fulfill(json({}, 204))
    }
    if (path === '/schedules' && method === 'GET') return route.fulfill(json(schedules))
    if (path === '/schedules' && method === 'POST') {
      const body = request.postDataJSON() as {
        name: string
        imageId: number
        cron: string
        scanners: string[]
        enabled: boolean
      }
      const created = {
        id: schedules.length + 1,
        name: body.name,
        imageId: body.imageId,
        cron: body.cron,
        scanners: body.scanners,
        enabled: body.enabled,
        nextRunAt: '2026-11-19T03:00:00Z',
        lastRunAt: null,
      }
      schedules.push(created)
      return route.fulfill(json(created))
    }
    if (path.startsWith('/schedules/') && !path.endsWith('/runs') && method === 'PUT') {
      const id = Number(path.split('/')[2])
      const body = request.postDataJSON() as Record<string, unknown>
      const target = schedules.find((item) => Number(item.id) === id)
      if (target) Object.assign(target, body)
      return route.fulfill(json(target ?? {}))
    }
    if (path.endsWith('/runs')) {
      return route.fulfill(json([{
        id: 99,
        imageId: 1,
        imageReference: 'alpine:3.20',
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
    if (path === '/scans/overview' && method === 'GET') return route.fulfill(json(scanOverview))
    if (path === '/scans' && method === 'GET') return route.fulfill(json(scanHistory))
    if (path === '/scans' && method === 'POST') return route.fulfill(json({ id: 100 }, 202))
    if (path.startsWith('/schedules/') && method === 'DELETE') {
      const id = Number(path.split('/')[2])
      const index = schedules.findIndex((item) => Number(item.id) === id)
      if (index >= 0) schedules.splice(index, 1)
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

test('login validates inputs and signs in through InputGroup password control', async ({ page }) => {
  let authenticated = false
  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace(/^\/api/, '')
    if (path === '/auth/me') {
      return authenticated
        ? route.fulfill(json({ username: 'admin' }))
        : route.fulfill(json({ error: 'unauthorized' }, 401))
    }
    if (path === '/auth/login') {
      const body = request.postDataJSON() as { username?: string; password?: string }
      if (body.username === 'admin' && body.password === 'secret-pass') {
        authenticated = true
        return route.fulfill(json({ username: 'admin' }))
      }
      return route.fulfill(json({ error: 'unauthorized' }, 401))
    }
    if (path === '/dashboard') {
      return route.fulfill(json({
        activeImages: 0,
        openFindings: 0,
        criticalOpenFindings: 0,
        scansLast24Hours: 0,
        findingsBySeverity: {},
        recentJobs: [],
      }))
    }
    return route.fulfill(json([]))
  })

  await page.goto('/login')
  await page.getByRole('button', { name: 'Sign in' }).click()
  await expect(page.getByText('Enter your username.')).toBeVisible()
  await expect(page.getByText('Enter your password.')).toBeVisible()

  await page.getByLabel('Username').fill('admin')
  await page.locator('#password').fill('secret-pass')
  await page.getByRole('button', { name: 'Sign in' }).click()

  await expect(page).toHaveURL(/\/$/)
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible()
})

test('image validation and CRUD work across the Images area', async ({ page }) => {
  await stubApi(page)
  await page.goto('/images')
  await expect(page.getByText('No images yet. Register a reference to begin.')).toBeVisible()

  await page.getByLabel('Image reference').fill('invalid ref with spaces')
  await page.getByRole('button', { name: 'Register image' }).click()
  await expect(page.getByLabel('Image reference')).toHaveAttribute('aria-invalid', 'true')
  await expect(page.getByText('Use a valid reference such as registry.example.com/app:1.0 without spaces.')).toBeVisible()

  await page.getByLabel('Image reference').fill('registry.example.com/app:1.0')
  await selectOption(page, page, 'Architecture', 'arm64')
  await page.getByRole('button', { name: 'Register image' }).click()

  await expect(page.getByRole('cell', { name: 'registry.example.com/app:1.0' })).toBeVisible()
  await expect(page.getByRole('cell', { name: 'arm64' }).first()).toBeVisible()

  await page.getByRole('button', { name: 'Remove' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Remove' }).click()
  await expect(page.getByText('No images yet. Register a reference to begin.')).toBeVisible()
})

test('repository creation, edit, validation, and removal work', async ({ page }) => {
  await stubApi(page)
  await page.goto('/repositories')

  await page.getByRole('button', { name: 'Add repository' }).first().click()
  const sheet = page.getByRole('dialog')
  await sheet.getByLabel('Name').fill('internal')
  await selectOption(sheet, page, 'Type', 'Docker Hub')
  await sheet.getByLabel('Registry URL').fill('https://registry.example.com')
  await sheet.getByRole('button', { name: 'Add repository' }).click()

  await expect(page.getByRole('cell', { name: 'internal' })).toBeVisible()
  await expect(page.getByRole('cell', { name: 'Docker Hub' })).toBeVisible()
  await expect(page.getByText('fp-e2e-12345')).toBeVisible()

  await page.getByRole('button', { name: 'Validate' }).click()
  await expect(page.getByText('Valid', { exact: true })).toBeVisible()

  await page.getByRole('button', { name: 'Edit' }).click()
  const editSheet = page.getByRole('dialog')
  await editSheet.getByLabel('Registry URL').fill('https://registry-1.docker.io')
  await editSheet.getByRole('button', { name: 'Save changes' }).click()
  await expect(page.getByRole('cell', { name: 'https://registry-1.docker.io' })).toBeVisible()

  await page.getByRole('button', { name: 'Remove' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Remove' }).click()
  await expect(page.getByText('No repositories configured yet.')).toBeVisible()
})

test('triage opens finding details and changes status', async ({ page }) => {
  await stubApi(page, {
    findings: [{
      id: 5,
      scanJobId: 1,
      scanner: 'trivy',
      vulnId: 'CVE-2026-0001',
      severity: 'HIGH',
      component: 'openssl',
      version: '3.0.1',
      detail: 'OpenSSL buffer overflow advisory detail',
      status: 'OPEN',
      createdAt: '2026-11-18T10:00:00Z',
    }],
  })

  await page.goto('/vulnerabilities')
  await expect(page.getByRole('button', { name: 'CVE-2026-0001' })).toBeVisible()

  await page.getByRole('button', { name: 'View finding details' }).click()
  const detailSheet = page.getByRole('dialog')
  await expect(detailSheet.getByText('OpenSSL buffer overflow advisory detail')).toBeVisible()
  await selectOption(detailSheet, page, 'Status', 'IGNORED')
  await detailSheet.getByRole('button', { name: 'Close' }).click()

  await expect(page.getByRole('combobox', { name: 'CVE-2026-0001 Status' })).toContainText('IGNORED')
})

test('vulnerabilities images tab shows last scan status, failure reason, and history', async ({ page }) => {
  const failedJob = {
    id: 42,
    imageId: 1,
    imageReference: 'ghcr.io/acme/api:1.4.0',
    scheduleId: null,
    status: 'FAILED',
    scanners: ['trivy', 'grype'],
    triggeredBy: 'scheduler',
    errorMessage: 'trivy: exit code 1 | grype: database download failed',
    createdAt: '2026-11-18T10:00:00Z',
    startedAt: '2026-11-18T10:00:01Z',
    finishedAt: '2026-11-18T10:02:11Z',
  }

  await stubApi(page, {
    scanOverview: [{
      imageId: 1,
      reference: 'ghcr.io/acme/api:1.4.0',
      architecture: 'amd64',
      sourceType: 'REGISTRY',
      scanCount: 3,
      lastJob: failedJob,
    }],
    scanHistory: [failedJob],
  })

  await page.goto('/vulnerabilities?tab=images')
  await expect(page.getByText('ghcr.io/acme/api:1.4.0', { exact: true }).first()).toBeVisible()
  await expect(page.getByText('Failed', { exact: true })).toBeVisible()
  await expect(page.getByText('trivy: exit code 1', { exact: false })).toBeVisible()

  await page.getByRole('button', { name: /Open scan history/ }).click()
  const sheet = page.getByRole('dialog')
  await expect(sheet.getByText('Scan history')).toBeVisible()
  await expect(sheet.getByText('grype: database download failed')).toBeVisible()
  await sheet.getByRole('button', { name: 'Close' }).click()

  await page.getByRole('tab', { name: 'Findings' }).click()
  await expect(page).toHaveURL(/\/vulnerabilities$/)
  await expect(page.getByRole('tab', { name: 'Findings' })).toHaveAttribute('aria-selected', 'true')
})

test('schedule creation, toggle, run history, and removal work', async ({ page }) => {
  await stubApi(page, {
    images: [{
      id: 1,
      reference: 'alpine:3.20',
      digest: null,
      sourceType: 'REGISTRY',
      architecture: 'amd64',
      sizeBytes: null,
      status: 'ACTIVE',
      createdAt: '2026-11-18T10:00:00Z',
    }],
  })
  await page.goto('/scheduled-scans')
  await expect(page.getByText('No schedules configured yet.')).toBeVisible()

  await page.getByRole('button', { name: 'New schedule' }).first().click()
  const sheet = page.getByRole('dialog')
  await sheet.getByLabel('Name').fill('nightly')
  await selectOption(sheet, page, 'Image', 'alpine:3.20 (amd64)')
  await sheet.getByRole('button', { name: 'Create schedule' }).click()

  await expect(page.getByRole('cell', { name: 'nightly', exact: true })).toBeVisible()

  const enableSwitch = page.getByRole('switch', { name: 'nightly Enabled' })
  await expect(enableSwitch).toHaveAttribute('data-state', 'checked')
  await enableSwitch.click()
  await expect(enableSwitch).toHaveAttribute('data-state', 'unchecked')

  await page.getByRole('button', { name: 'Runs' }).click()
  const runsSheet = page.getByRole('dialog')
  await expect(runsSheet.getByText('Execution history')).toBeVisible()
  await expect(runsSheet.getByText('#99')).toBeVisible()
  await runsSheet.getByRole('button', { name: 'Close' }).click()

  await page.getByRole('button', { name: 'Run now' }).click()
  await page.getByRole('button', { name: 'Remove' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Remove' }).click()
  await expect(page.getByText('No schedules configured yet.')).toBeVisible()
})

test('theme and language preferences persist across reloads', async ({ page }) => {
  await stubApi(page)
  await page.goto('/')

  await page.getByRole('button', { name: 'Dark' }).click()
  await expect(page.locator('html')).toHaveClass(/dark/)

  await selectOption(page, page, 'Language', 'Español')
  const nav = page.getByRole('navigation', { name: 'Navegación principal' })
  await expect(nav.getByRole('link', { name: 'Panel' })).toBeVisible()
  await expect(nav.getByRole('link', { name: 'Scans programados' })).toBeVisible()

  await page.reload()
  await expect(page.locator('html')).toHaveClass(/dark/)
  await expect(page.getByRole('link', { name: 'Panel' })).toBeVisible()
  await expect(page.getByRole('combobox', { name: 'Idioma' })).toContainText('Español')
})

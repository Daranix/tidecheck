import { expect, test, type Locator, type Page } from '@playwright/test'

const json = (body: unknown, status = 200) => ({
  status,
  contentType: 'application/json',
  body: JSON.stringify(body),
})

interface Fixtures {
  session?: Record<string, unknown> | null
  authConfig?: { ssoEnabled: boolean; providerName: string }
  settings?: Record<string, unknown>
  users?: Array<Record<string, unknown>>
  images?: Array<Record<string, unknown>>
  registries?: Array<Record<string, unknown>>
  codeRepositories?: Array<Record<string, unknown>>
  codeAnalysisJobs?: Array<Record<string, unknown>>
  schedules?: Array<Record<string, unknown>>
  findings?: Array<Record<string, unknown>>
  codeFindings?: Array<Record<string, unknown>>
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
  const session =
    fixtures.session === undefined
      ? {
          username: 'admin',
          role: 'ADMIN',
          authSource: 'LOCAL',
          hasPassword: true,
          email: 'admin@acme.test',
        }
      : fixtures.session
  const authConfig = fixtures.authConfig ?? { ssoEnabled: false, providerName: 'Single sign-on' }
  const currentSettings: Record<string, unknown> = fixtures.settings ?? {
    general: { defaultScanners: ['trivy', 'grype'] },
    ai: {
      mode: 'none',
      endpoint: '',
      endpointHost: null,
      modelId: '',
      apiKeyConfigured: false,
      reasoningEffort: 'medium',
      requireConfirmation: false,
    },
    capabilities: { aiChat: false, findingExplanation: false },
    updatedBy: null,
    updatedAt: null,
  }
  const users = [...(fixtures.users ?? [])]
  const images = [...(fixtures.images ?? [])]
  const registries = [...(fixtures.registries ?? [])]
  const codeRepositories = [...(fixtures.codeRepositories ?? [])]
  const codeAnalysisJobs: Array<Record<string, unknown>> = [...(fixtures.codeAnalysisJobs ?? [])]
  let codeAnalysisHistoryReads = 0
  const schedules = [...(fixtures.schedules ?? [])]
  const findings = [...(fixtures.findings ?? [])]
  const codeFindings = [...(fixtures.codeFindings ?? [])]
  const scanOverview = [...(fixtures.scanOverview ?? [])]
  const scanHistory = [...(fixtures.scanHistory ?? [])]

  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname.replace(/^\/api/, '')
    const method = request.method()

    if (path === '/auth/config') return route.fulfill(json(authConfig))
    if (path === '/auth/me') {
      return session
        ? route.fulfill(json(session))
        : route.fulfill(json({ error: 'unauthorized' }, 401))
    }
    if (path === '/auth/login') return route.fulfill(json(session ?? { username: 'admin' }))
    if (path === '/auth/password' && method === 'POST') {
      return route.fulfill(json({ username: session?.username ?? 'admin' }))
    }
    if (path === '/auth/profile' && (method === 'PATCH' || method === 'PUT')) {
      const body = request.postDataJSON() as { displayName?: string | null; email?: string | null }
      if (session) {
        session.displayName = body.displayName ?? null
        session.email = body.email ?? null
      }
      return route.fulfill(json(session))
    }
    if (path === '/auth/logout') return route.fulfill(json({}, 204))
    if (path === '/settings' && method === 'GET') return route.fulfill(json(currentSettings))
    if (path === '/api-keys' && method === 'GET') return route.fulfill(json([]))
    if (path === '/settings/general' && method === 'PUT') {
      const body = request.postDataJSON() as { defaultScanners: string[] }
      currentSettings.general = { defaultScanners: body.defaultScanners }
      currentSettings.updatedBy = session?.username ?? 'admin'
      currentSettings.updatedAt = '2026-11-22T12:00:00Z'
      return route.fulfill(json(currentSettings))
    }
    if (path === '/settings/ai' && method === 'PUT') {
      const body = request.postDataJSON() as {
        mode: string
        endpoint: string
        modelId: string
        apiKey?: string
        clearApiKey?: boolean
        reasoningEffort: string
        requireConfirmation: boolean
      }
      const prevAi = currentSettings.ai as Record<string, unknown>
      let endpointHost: string | null = null
      if (body.endpoint) {
        try {
          endpointHost = new URL(body.endpoint).host
        } catch {
          endpointHost = body.endpoint
        }
      }
      const apiKeyConfigured = body.clearApiKey
        ? false
        : Boolean(body.apiKey) || Boolean(prevAi.apiKeyConfigured)
      currentSettings.ai = {
        mode: body.mode,
        endpoint: body.endpoint,
        endpointHost,
        modelId: body.modelId,
        apiKeyConfigured,
        reasoningEffort: body.reasoningEffort,
        requireConfirmation: body.requireConfirmation,
      }
      const enabled = body.mode !== 'none'
      currentSettings.capabilities = { aiChat: enabled, findingExplanation: enabled }
      currentSettings.updatedBy = session?.username ?? 'admin'
      currentSettings.updatedAt = '2026-11-22T12:05:00Z'
      return route.fulfill(json(currentSettings))
    }
    if (path === '/settings/ai/test' && method === 'POST') {
      return route.fulfill(json({ ok: true, latencyMs: 42 }))
    }
    if (path === '/users' && method === 'GET') {
      const q = (url.searchParams.get('q') ?? '').trim().toLowerCase()
      const filtered = q
        ? users.filter(
            (u) =>
              String(u.username).toLowerCase().includes(q)
              || String(u.email ?? '').toLowerCase().includes(q),
          )
        : users
      return route.fulfill(
        json({
          items: filtered,
          totalItems: filtered.length,
          totalPages: 1,
          page: 1,
          size: 100,
        }),
      )
    }
    if (path === '/users' && method === 'POST') {
      const body = request.postDataJSON() as {
        username: string
        email?: string | null
        role?: string
      }
      const created = {
        id: users.length + 1,
        username: body.username,
        email: body.email ?? null,
        role: body.role ?? 'MEMBER',
        status: 'ACTIVE',
        hasPassword: true,
        authSources: ['LOCAL'],
        lastLoginAt: null,
        createdAt: '2026-11-22T10:00:00Z',
        updatedAt: '2026-11-22T10:00:00Z',
      }
      users.push(created)
      return route.fulfill(json(created, 201))
    }
    if (path.startsWith('/users/') && path.endsWith('/password') && method === 'POST') {
      return route.fulfill(json({}, 204))
    }
    if (path.startsWith('/users/') && method === 'PATCH') {
      const id = Number(path.split('/')[2])
      const body = request.postDataJSON() as Record<string, unknown>
      const target = users.find((u) => Number(u.id) === id)
      if (target) Object.assign(target, body)
      return route.fulfill(json(target ?? {}))
    }
    if (path.startsWith('/users/') && method === 'DELETE') {
      const id = Number(path.split('/')[2])
      const idx = users.findIndex((u) => Number(u.id) === id)
      if (idx >= 0) users.splice(idx, 1)
      return route.fulfill(json({}, 204))
    }
    if (path === '/dashboard') {
      return route.fulfill(json({
        activeImages: images.length,
        openFindings: findings.length,
        criticalOpenFindings: 0,
        scansLast24Hours: 1,
        findingsBySeverity: findings.length ? { HIGH: findings.length } : {},
        recentJobs: [],
        charts: {
          severity: {
            total: findings.length,
            slices: findings.length
              ? [{ severity: 'HIGH', count: findings.length, percent: 100 }]
              : [],
          },
          scanStatus: { total: 0, successRate: 0, slices: [] },
          scannerActivity: [],
        },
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
    if (path === '/registries' && method === 'GET') return route.fulfill(json(registries))
    if (path === '/registries/types' && method === 'GET') {
      return route.fulfill(json(['DOCKER_HUB', 'GHCR', 'GITLAB', 'GITEA', 'GENERIC', 'NEXUS3', 'AZURE', 'GAR']))
    }
    if (path === '/registries' && method === 'POST') {
      const body = request.postDataJSON() as { name: string; url: string; registryType: string }
      const created = {
        id: registries.length + 1,
        name: body.name,
        url: body.url,
        registryType: body.registryType,
        credentialFingerprint: 'fp-e2e-12345678',
        createdAt: '2026-11-18T10:00:00Z',
      }
      registries.push(created)
      return route.fulfill(json(created))
    }
    if (path.startsWith('/registries/') && path.endsWith('/catalog') && method === 'GET') {
      return route.fulfill(json({ images: [], message: 'No images discovered' }))
    }
    if (path.startsWith('/registries/') && method === 'PUT') {
      const id = Number(path.split('/')[2])
      const body = request.postDataJSON() as { url: string; registryType: string }
      const target = registries.find((item) => Number(item.id) === id)
      if (target) {
        target.url = body.url
        target.registryType = body.registryType
      }
      return route.fulfill(json(target ?? {}))
    }
    if (path.endsWith('/validate') && method === 'POST') {
      return route.fulfill(json({ valid: true, message: 'reachable', credentialFingerprint: 'fp-e2e-12345678' }))
    }
    if (path.startsWith('/registries/') && method === 'DELETE') {
      const id = Number(path.split('/')[2])
      const index = registries.findIndex((item) => Number(item.id) === id)
      if (index >= 0) registries.splice(index, 1)
      return route.fulfill(json({}, 204))
    }
    if (path === '/code-repositories' && method === 'GET') {
      return route.fulfill(json(codeRepositories))
    }
    if (path === '/code-repositories' && method === 'POST') {
      const body = request.postDataJSON() as { name: string; gitUrl: string; branch: string }
      const created = {
        id: codeRepositories.length + 1,
        name: body.name,
        gitUrl: body.gitUrl,
        branch: body.branch,
        credentialFingerprint: 'fp-e2e-12345678',
        createdAt: '2026-11-18T10:00:00Z',
      }
      codeRepositories.push(created)
      return route.fulfill(json(created))
    }
    if (path === '/code-repositories/connectivity' && method === 'POST') {
      const body = request.postDataJSON() as { gitUrl: string }
      return route.fulfill(json({
        gitUrl: body.gitUrl,
        reachable: true,
        defaultBranch: 'trunk',
        branches: ['release/2.0', 'trunk'],
        message: null,
      }))
    }
    if (path.endsWith('/code-analysis') && method === 'POST') {
      const queued = {
        id: '44',
        status: 'QUEUED',
        branch: 'main',
        commit: null,
        startedAt: null,
        finishedAt: null,
        errorMessage: null,
        findingCounts: {},
      }
      codeAnalysisJobs.unshift(queued)
      return route.fulfill(json(queued, 202))
    }
    if (/^\/code-repositories\/\d+\/code-analysis\/summary$/.test(path) && method === 'GET') {
      const latest = codeAnalysisJobs[0] ?? null
      const completed = codeAnalysisJobs.find((job) => job.status === 'COMPLETED') ?? null
      return route.fulfill(json({
        latestJob: latest,
        job: completed,
        inventory: completed
          ? {
              fileCount: 1,
              lineCount: 12,
              truncated: false,
              languages: [{ language: 'TypeScript', files: 1, lines: 12 }],
              files: [{
                path: 'src/server.ts',
                language: 'TypeScript',
                lines: 12,
                findingCounts: { HIGH: 1 },
              }],
            }
          : null,
      }))
    }
    if (/^\/code-repositories\/\d+\/code-analysis\/\d+\/file$/.test(path) && method === 'GET') {
      const filePath = url.searchParams.get('path') ?? 'src/server.ts'
      const lines = Array.from({ length: 160 }, (_, index) =>
        index === 1 ? 'eval(input)' : `const value${index} = read(${index})`,
      )
      return route.fulfill(json({
        path: filePath,
        language: 'TypeScript',
        lineCount: lines.length,
        content: `${lines.join('\n')}\n`,
        truncated: false,
        findings: [{
          id: '77',
          ruleId: 'javascript.lang.security.audit.eval-detected',
          severity: 'HIGH',
          filePath,
          startLine: 2,
          endLine: 2,
          message: 'Avoid evaluating user input.',
          codeSnippet: 'eval(input)',
        }],
      }))
    }
    if (/^\/code-repositories\/\d+\/code-analysis\/\d+$/.test(path) && method === 'GET') {
      return route.fulfill(json({
        job: codeAnalysisJobs[0],
        findings: [{
          id: '77',
          ruleId: 'javascript.lang.security.audit.eval-detected',
          severity: 'HIGH',
          filePath: 'src/server.ts',
          startLine: 12,
          endLine: 12,
          message: 'Avoid evaluating user input.',
          codeSnippet: 'eval(input)',
        }],
      }))
    }
    if (/^\/code-repositories\/\d+\/code-analysis$/.test(path) && method === 'GET') {
      codeAnalysisHistoryReads += 1
      if (codeAnalysisHistoryReads > 1 && codeAnalysisJobs[0]) {
        Object.assign(codeAnalysisJobs[0], {
          status: 'COMPLETED',
          findingCounts: { HIGH: 1 },
        })
      }
      return route.fulfill(json({
        items: codeAnalysisJobs,
        totalItems: codeAnalysisJobs.length,
        totalPages: 1,
        page: 1,
        size: 100,
      }))
    }
    if (path.startsWith('/code-repositories/') && method === 'PUT') {
      const id = Number(path.split('/')[2])
      const body = request.postDataJSON() as { name: string; gitUrl: string; branch: string }
      const target = codeRepositories.find((item) => Number(item.id) === id)
      if (target) {
        target.name = body.name
        target.gitUrl = body.gitUrl
        target.branch = body.branch
      }
      return route.fulfill(json(target ?? {}))
    }
    if (/^\/code-repositories\/\d+\/code-analysis\/old$/.test(path) && method === 'DELETE') {
      const keep = codeAnalysisJobs.find((job) => job.status === 'COMPLETED') ?? null
      const before = codeAnalysisJobs.length
      for (let index = codeAnalysisJobs.length - 1; index >= 0; index -= 1) {
        const job = codeAnalysisJobs[index]!
        const finished = job.status === 'COMPLETED' || job.status === 'FAILED'
        if (finished && job.id !== keep?.id) {
          codeAnalysisJobs.splice(index, 1)
        }
      }
      return route.fulfill(json({ deleted: before - codeAnalysisJobs.length }))
    }
    if (path.startsWith('/code-repositories/') && method === 'DELETE') {
      const id = Number(path.split('/')[2])
      const index = codeRepositories.findIndex((item) => Number(item.id) === id)
      if (index >= 0) codeRepositories.splice(index, 1)
      return route.fulfill(json({}, 204))
    }
    if (path === '/code-findings' && method === 'GET') {
      const pageNumber = Number(url.searchParams.get('page') ?? 1)
      const pageSize = Number(url.searchParams.get('size') ?? 100)
      const ignored = url.searchParams.get('ignored')
      const filtered = ignored
        ? codeFindings.filter((finding) => String(finding.ignored) === ignored)
        : codeFindings
      const start = (pageNumber - 1) * pageSize
      return route.fulfill(json({
        items: filtered.slice(start, start + pageSize),
        totalItems: filtered.length,
        totalPages: Math.max(1, Math.ceil(filtered.length / pageSize)),
        page: pageNumber,
        size: pageSize,
      }))
    }
    if (path.startsWith('/code-findings/') && path.endsWith('/triage') && method === 'PATCH') {
      const id = Number(path.split('/')[2])
      const body = request.postDataJSON() as { ignored?: boolean; note?: string }
      const finding = codeFindings.find((item) => Number(item.id) === id)
      if (finding) {
        if (body.ignored !== undefined) finding.ignored = body.ignored
        if (body.note !== undefined) finding.note = body.note
      }
      return route.fulfill(json({}, 204))
    }
    if (path === '/findings') return route.fulfill(json(findings))
    if (path.startsWith('/findings/') && path.endsWith('/explain') && method === 'POST') {
      return route.fulfill({
        status: 200,
        contentType: 'text/plain; charset=utf-8',
        body: 'Advisory explanation: upgrade OpenSSL to 3.0.12.',
      })
    }
    if (path.startsWith('/findings/') && path.endsWith('/triage') && method === 'PATCH') {
      const id = Number(path.split('/')[2])
      const body = request.postDataJSON() as { ignored?: boolean; note?: string }
      const finding = findings.find((item) => Number(item.id) === id)
      if (finding) {
        if (body.ignored !== undefined) finding.ignored = body.ignored
        if (body.note !== undefined) finding.note = body.note
      }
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
        id: '99',
        imageId: '1',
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
    if (path === '/scans' && method === 'POST') return route.fulfill(json({ id: '100' }, 202))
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
        charts: {
          severity: { total: 0, slices: [] },
          scanStatus: { total: 0, successRate: 0, slices: [] },
          scannerActivity: [],
        },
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

test('registry creation, edit, validation, and removal work', async ({ page }) => {
  await stubApi(page)
  await page.goto('/registries')

  await page.getByRole('button', { name: 'Add repository' }).first().click()
  const sheet = page.getByRole('dialog')
  await sheet.getByLabel('Name').fill('internal')
  await selectOption(sheet, page, 'Type', 'Docker Hub')
  await sheet.getByLabel('Registry URL').fill('https://registry.example.com')
  await sheet.getByRole('button', { name: 'Add repository' }).click()

  await expect(page.getByRole('cell', { name: 'internal' })).toBeVisible()
  await expect(page.getByRole('cell', { name: 'Docker Hub' })).toBeVisible()
  // The credential fingerprint is never listed; the column was removed on purpose.
  await expect(page.getByText('fp-e2e-12345')).toHaveCount(0)

  await page.getByRole('button', { name: 'Validate' }).click()
  await expect(page.getByText('Valid', { exact: true })).toBeVisible()

  await page.getByRole('button', { name: 'Edit' }).click()
  const editSheet = page.getByRole('dialog')
  await editSheet.getByLabel('Registry URL').fill('https://registry-1.docker.io')
  await editSheet.getByRole('button', { name: 'Save changes' }).click()
  await expect(page.getByRole('cell', { name: 'https://registry-1.docker.io' })).toBeVisible()

  await page.getByRole('button', { name: 'Remove' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Remove' }).click()
  await expect(page.getByText('No container registries configured yet.')).toBeVisible()
})

test('code repository form suggests a name and offers the remote branches after checking connectivity', async ({ page }) => {
  await stubApi(page)
  await page.goto('/code-repositories')

  await page.getByTestId('add-code-repository').click()
  const sheet = page.getByTestId('code-repository-form')
  await sheet.getByLabel('Git URL').fill('https://github.com/acme/payments-api.git')
  await expect(sheet.getByLabel('Name')).toHaveValue('payments-api')

  await sheet.getByTestId('check-connectivity').click()
  await expect(sheet.getByTestId('connectivity-status')).toContainText('Reachable')
  await expect(sheet.getByTestId('connectivity-branches')).toContainText('Default branch: trunk')
  // The free-text branch becomes a selector seeded with the remote's default branch.
  await expect(sheet.getByRole('combobox', { name: 'Branch' })).toContainText('trunk')

  await sheet.getByTestId('submit-code-repository').click()
  await expect(page.getByTestId('code-repository-1')).toBeVisible()
})

test('code analysis is queued and listed inline with its findings', async ({ page }) => {
  await stubApi(page, {
    codeRepositories: [{
      id: '1',
      name: 'checkout-service',
      gitUrl: 'https://github.com/acme/service.git',
      branch: 'main',
      credentialFingerprint: null,
      createdAt: '2026-11-18T10:00:00Z',
    }],
  })

  await page.goto('/code-repositories/1')
  await expect(page.getByTestId('code-repository-title')).toContainText('checkout-service')
  await expect(page.getByTestId('code-repository-git-url')).toContainText(
    'https://github.com/acme/service.git',
  )

  const queuedResponse = page.waitForResponse(
    (response) =>
      response.url().includes('/api/code-repositories/1/code-analysis')
      && response.request().method() === 'POST',
  )
  await page.getByTestId('analyze-code').click()
  const response = await queuedResponse
  expect(response.status()).toBe(202)
  expect((await response.json()).status).toBe('QUEUED')

  await page.getByTestId('detail-tab-analyses').click()

  const findingsButton = page.getByTestId('analysis-findings-44')
  await expect(findingsButton).toBeVisible()
  await expect(findingsButton).toHaveAttribute('href', '/code-repositories/1/scan/44/findings')
  await findingsButton.click()

  await expect(page).toHaveURL('/code-repositories/1/scan/44/findings')
  await expect(page.getByTestId('code-findings-title')).toBeVisible()
  await expect(page.getByTestId('scan-summary')).toBeVisible({ timeout: 8000 })
  await expect(page.getByTestId('findings-count')).toContainText('1')
  const fileGroup = page.getByTestId('finding-file-src/server.ts')
  await expect(fileGroup).toContainText('src/server.ts')
  const findingCard = page.getByTestId('finding-card-77')
  await expect(findingCard).toContainText('javascript.lang.security.audit.eval-detected')
  await expect(findingCard).toContainText('L12–12')
  await expect(page.getByTestId('finding-snippet-77')).toBeVisible()

  await findingCard.hover()
  await expect(page.getByTestId('finding-description-77')).toContainText(
    'Avoid evaluating user input.',
  )

  await page.getByTestId('findings-search').fill('no-such-rule')
  await expect(page.getByTestId('findings-filter-empty')).toBeVisible()
})

test('clearing old scans keeps the latest completed analysis', async ({ page }) => {
  await stubApi(page, {
    codeRepositories: [{
      id: '1',
      name: 'checkout-service',
      gitUrl: 'https://github.com/acme/service.git',
      branch: 'main',
      credentialFingerprint: null,
      createdAt: '2026-11-18T10:00:00Z',
    }],
    codeAnalysisJobs: [
      {
        id: '50',
        status: 'COMPLETED',
        branch: 'main',
        commit: 'newest000000',
        startedAt: '2026-11-20T10:00:00Z',
        finishedAt: '2026-11-20T10:00:12Z',
        errorMessage: null,
        findingCounts: { HIGH: 1 },
      },
      {
        id: '49',
        status: 'COMPLETED',
        branch: 'main',
        commit: 'older1111111',
        startedAt: '2026-11-19T10:00:00Z',
        finishedAt: '2026-11-19T10:00:12Z',
        errorMessage: null,
        findingCounts: { LOW: 2 },
      },
      {
        id: '48',
        status: 'FAILED',
        branch: 'main',
        commit: 'broken222222',
        startedAt: '2026-11-18T10:00:00Z',
        finishedAt: '2026-11-18T10:00:05Z',
        errorMessage: 'git clone failed',
        findingCounts: {},
      },
    ],
  })

  await page.goto('/code-repositories/1')
  await page.getByTestId('detail-tab-analyses').click()

  const clearButton = page.getByTestId('clear-old-scans')
  await expect(clearButton).toBeEnabled()
  await expect(page.getByTestId('analysis-row')).toHaveCount(3)

  await clearButton.click()
  const dialog = page.getByTestId('confirm-delete-dialog')
  await expect(dialog).toContainText('2 old analysis run(s)')
  await dialog.getByTestId('confirm-delete-action').click()

  await expect(clearButton).toBeDisabled()
  await expect(page.getByTestId('analysis-row')).toHaveCount(1)
  await expect(page.getByTestId('analysis-row')).toContainText('newest000000')
})

test('clicking a flagged file previews its source inline in the Files tab', async ({ page }) => {
  await stubApi(page, {
    codeRepositories: [{
      id: '1',
      name: 'checkout-service',
      gitUrl: 'https://github.com/acme/service.git',
      branch: 'main',
      credentialFingerprint: null,
      createdAt: '2026-11-18T10:00:00Z',
    }],
    codeAnalysisJobs: [{
      id: '44',
      status: 'COMPLETED',
      branch: 'main',
      commit: 'abc123def456',
      startedAt: '2026-11-18T10:00:00Z',
      finishedAt: '2026-11-18T10:00:12Z',
      errorMessage: null,
      findingCounts: { HIGH: 1 },
    }],
  })

  await page.goto('/code-repositories/1')
  await expect(page.getByTestId('code-file-preview-empty')).toBeVisible()
  await expect(page.getByTestId('code-file-tree')).toBeVisible()

  // The top summary and languages blocks collapse from their headers.
  const summaryToggle = page.getByTestId('summary-block-toggle')
  await expect(summaryToggle).toHaveAttribute('aria-expanded', 'true')
  await summaryToggle.click()
  await expect(summaryToggle).toHaveAttribute('aria-expanded', 'false')
  await summaryToggle.click()
  const languagesToggle = page.getByTestId('languages-block-toggle')
  await languagesToggle.click()
  await expect(languagesToggle).toHaveAttribute('aria-expanded', 'false')
  await languagesToggle.click()

  // The divider between the file list and the preview resizes both columns.
  const filesBlock = page.getByTestId('files-block')
  const widthBefore = (await filesBlock.boundingBox())!.width
  const handle = (await page.getByTestId('files-resizer').boundingBox())!
  await page.mouse.move(handle.x + handle.width / 2, handle.y + handle.height / 2)
  await page.mouse.down()
  await page.mouse.move(handle.x + handle.width / 2 + 80, handle.y + handle.height / 2)
  await page.mouse.up()
  expect((await filesBlock.boundingBox())!.width).toBeGreaterThan(widthBefore + 40)

  await page.getByTestId('file-tree-toggle-src').click()

  const openRow = page.getByTestId('file-tree-open-src/server.ts')
  await expect(openRow).toHaveAttribute('type', 'button')
  await expect(openRow).toHaveClass(/cursor-pointer/)
  await openRow.click()
  await expect(openRow).toHaveAttribute('aria-current', 'true')

  await expect(page).toHaveURL('/code-repositories/1')
  await expect(page.getByTestId('code-file-preview')).toBeVisible()
  await expect(page.getByTestId('code-file-preview')).toContainText('src/server.ts')
  await expect(page.getByTestId('code-file-code')).toContainText('eval(input)')

  await page.getByTestId('file-source-line-2').hover()
  await expect(page.getByTestId('file-source-finding-77')).toBeVisible()
  await expect(page.getByTestId('file-source-finding-message-77')).toContainText(
    'Avoid evaluating user input.',
  )

  // Clicking the line opens the detail dock at the bottom instead of a floating card.
  await page.getByTestId('file-source-line-2').click()
  const dock = page.getByTestId('file-source-dock')
  await expect(dock).toBeVisible()
  await expect(page.getByTestId('file-source-hover')).toBeHidden()
  await page.mouse.move(2, 2)
  await expect(dock).toBeVisible()

  // Scrolling keeps the dock open and in place.
  const dockBox = (await dock.boundingBox())!
  await page.getByTestId('file-source-line-2').evaluate((el) => el.closest('pre')?.scrollBy(0, 120))
  await expect(dock).toBeVisible()
  expect((await dock.boundingBox())!.y).toBe(dockBox.y)

  // Dragging its header resizes it.
  const dockGrip = (await page.getByTestId('file-source-dock-resize').boundingBox())!
  await page.mouse.move(dockGrip.x + dockGrip.width / 2, dockGrip.y + dockGrip.height / 2)
  await page.mouse.down()
  await page.mouse.move(dockGrip.x + dockGrip.width / 2, dockGrip.y + dockGrip.height / 2 - 50)
  await page.mouse.up()
  expect((await dock.boundingBox())!.height).toBeGreaterThan(dockBox.height + 20)

  await page.getByTestId('file-source-copy-77').click()
  await expect(page.getByTestId('file-source-copy-77')).toHaveAttribute('data-copied', 'true')
  await page.getByTestId('file-source-dock-close').click()
  await expect(dock).toBeHidden()
})

test('a numbered file URL renders the scan tree beside the source', async ({ page }) => {
  await stubApi(page, {
    codeRepositories: [{
      id: '1',
      name: 'checkout-service',
      gitUrl: 'https://github.com/acme/service.git',
      branch: 'main',
      credentialFingerprint: null,
      createdAt: '2026-11-18T10:00:00Z',
    }],
    codeAnalysisJobs: [{
      id: '44',
      status: 'COMPLETED',
      branch: 'main',
      commit: 'abc123def456',
      startedAt: '2026-11-18T10:00:00Z',
      finishedAt: '2026-11-18T10:00:12Z',
      errorMessage: null,
      findingCounts: { HIGH: 1 },
    }],
  })

  await page.goto('/code-repositories/1/scan/44/file/src/server.ts')

  await expect(page.getByTestId('scan-file-open-src/server.ts')).toHaveAttribute(
    'aria-current',
    'page',
  )
  await expect(page.getByTestId('code-file-code')).toContainText('eval(input)')

  await page.goto('/code-repositories/1/scan/44/findings')
  await page.getByTestId('finding-file-open-src/server.ts').click()

  await expect(page).toHaveURL('/code-repositories/1/scan/44/file/src/server.ts')
  await expect(page.getByTestId('code-file-code')).toContainText('eval(input)')
})

test('triage opens finding details and stores an ignored note', async ({ page }) => {
  await stubApi(page, {
    findings: [{
      id: '5',
      scanJobId: '1',
      scanner: 'trivy',
      vulnId: 'CVE-2026-0001',
      severity: 'HIGH',
      component: 'openssl',
      version: '3.0.1',
      detail: 'OpenSSL buffer overflow advisory detail',
      sources: [],
      ignored: false,
      note: null,
      createdAt: '2026-11-18T10:00:00Z',
    }],
  })

  await page.goto('/vulnerabilities')
  const findingLink = page.getByRole('link', { name: 'CVE-2026-0001' })
  await expect(findingLink).toBeVisible()
  await expect(findingLink).toHaveAttribute('href', /findingId=5/)
  await expect(findingLink).toHaveCSS('cursor', 'pointer')

  await page.getByRole('button', { name: 'View finding details' }).click()
  const detailSheet = page.getByRole('dialog')
  await expect(detailSheet.getByText('OpenSSL buffer overflow advisory detail')).toBeVisible()
  await detailSheet.getByRole('checkbox', { name: 'Ignored' }).click()
  await detailSheet.getByLabel('Note').fill('accepted risk')
  const triageRequest = page.waitForRequest(
    (request) => request.url().includes('/api/findings/5/triage') && request.method() === 'PATCH',
  )
  await detailSheet.getByRole('button', { name: 'Save' }).click()
  expect((await triageRequest).postDataJSON()).toEqual({ ignored: true, note: 'accepted risk' })
})

test('code findings are separately filtered and triaged without changing container findings', async ({ page }) => {
  await stubApi(page, {
    findings: [{
      id: '5',
      scanJobId: '1',
      scanner: 'trivy',
      vulnId: 'CVE-2026-0001',
      severity: 'HIGH',
      component: 'openssl',
      version: '3.0.1',
      detail: 'OpenSSL buffer overflow advisory detail',
      sources: [],
      ignored: false,
      note: null,
      createdAt: '2026-11-18T10:00:00Z',
    }],
    codeFindings: [{
      source: 'CODE',
      id: '77',
      codeRepositoryId: '1',
      codeRepositoryName: 'Acme source',
      analysisJobId: '44',
      ruleId: 'javascript.lang.security.audit.eval-detected',
      severity: 'HIGH',
      filePath: 'src/server.ts',
      startLine: 12,
      endLine: 12,
      message: 'Avoid evaluating user input.',
      codeSnippet: 'eval(input)',
      ignored: false,
      note: null,
      createdAt: '2026-11-18T10:00:00Z',
    }],
  })

  await page.goto('/vulnerabilities')
  await expect(page.getByRole('link', { name: 'CVE-2026-0001' })).toBeVisible()
  await expect(page.getByText('javascript.lang.security.audit.eval-detected')).toHaveCount(0)

  await selectOption(page, page, 'Finding source', 'Code')
  await expect(page.getByRole('table').getByText('Code', { exact: true })).toBeVisible()
  await expect(page.getByRole('link', {
    name: 'javascript.lang.security.audit.eval-detected',
  })).toBeVisible()
  await expect(page.getByRole('link', { name: 'CVE-2026-0001' })).toHaveCount(0)

  await page.getByRole('button', { name: 'View finding details' }).click()
  const detailSheet = page.getByRole('dialog')
  await expect(detailSheet.getByText('Acme source')).toBeVisible()
  await expect(detailSheet.getByText('src/server.ts:12')).toBeVisible()
  await detailSheet.getByRole('checkbox', { name: 'Ignored' }).click()
  await detailSheet.getByLabel('Note').fill('false positive')
  const triageRequest = page.waitForRequest(
    (request) =>
      request.url().includes('/api/code-findings/77/triage') && request.method() === 'PATCH',
  )
  await detailSheet.getByRole('button', { name: 'Save' }).click()
  expect((await triageRequest).postDataJSON()).toEqual({ ignored: true, note: 'false positive' })
})

test('vulnerabilities images tab shows last scan status, failure reason, and history', async ({ page }) => {
  const failedJob = {
    id: '42',
    imageId: '1',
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
      imageId: '1',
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
  const queuedImageIds: string[] = []
  await stubApi(page, {
    images: [
      {
        id: '1',
        reference: 'alpine:3.20',
        digest: null,
        sourceType: 'REGISTRY',
        architecture: 'amd64',
        sizeBytes: null,
        status: 'ACTIVE',
        createdAt: '2026-11-18T10:00:00Z',
      },
      {
        id: '2',
        reference: 'nginx:1.27',
        digest: null,
        sourceType: 'REGISTRY',
        architecture: 'arm64',
        sizeBytes: null,
        status: 'ACTIVE',
        createdAt: '2026-11-18T10:05:00Z',
      },
    ],
  })
  await page.route('**/api/scans', async (route) => {
    if (route.request().method() === 'POST') {
      const body = route.request().postDataJSON() as { imageId: string }
      queuedImageIds.push(body.imageId)
      return route.fulfill(json({ id: '100' + queuedImageIds.length }, 202))
    }
    return route.fallback()
  })

  await page.goto('/scheduled-scans')
  await expect(page.getByText('No schedules configured yet.')).toBeVisible()

  // Create a schedule targeting a single image via the modal picker + search
  await page.getByRole('button', { name: 'New schedule' }).first().click()
  const sheet = page.getByRole('dialog', { name: 'Create scan schedule' })
  await sheet.getByLabel('Name').fill('nightly')
  await sheet.getByRole('combobox', { name: 'Image' }).click()
  const picker = page.getByRole('dialog', { name: 'Select target image' })
  await picker.getByPlaceholder('Search by reference, architecture, or source…').fill('alpine')
  await expect(picker.getByRole('option', { name: 'nginx:1.27 (arm64)' })).toHaveCount(0)
  await picker.getByRole('option', { name: 'alpine:3.20 (amd64)', exact: true }).click()
  await expect(picker).toHaveCount(0)
  await sheet.getByRole('button', { name: 'Create schedule' }).click()

  await expect(page.getByRole('cell', { name: 'nightly', exact: true })).toBeVisible()

  // Create a second schedule targeting all tracked images
  await page.getByRole('button', { name: 'New schedule' }).first().click()
  await sheet.getByLabel('Name').fill('fleet-nightly')
  await expect(sheet.getByRole('combobox', { name: 'Image' })).toContainText('All images')
  await sheet.getByRole('button', { name: 'Create schedule' }).click()
  await expect(page.getByRole('cell', { name: 'fleet-nightly', exact: true })).toBeVisible()
  await expect(page.getByText('All images', { exact: true }).first()).toBeVisible()

  const fleetRow = page.getByRole('row', { name: /fleet-nightly/ })
  await fleetRow.getByRole('button', { name: 'Run now' }).click()
  await expect.poll(() => [...queuedImageIds]).toEqual(['1', '2'])

  await fleetRow.getByRole('button', { name: 'Remove' }).click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Remove' }).click()
  await expect(page.getByRole('cell', { name: 'fleet-nightly', exact: true })).toHaveCount(0)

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

test('configuring AI provider unlocks AI Chat without reload and enables finding explanations', async ({ page }) => {
  await stubApi(page, {
    findings: [{
      id: '5',
      scanJobId: '1',
      scanner: 'trivy',
      vulnId: 'CVE-2026-0001',
      severity: 'HIGH',
      component: 'openssl',
      version: '3.0.1',
      detail: 'OpenSSL buffer overflow advisory detail',
      sources: [],
      ignored: false,
      note: null,
      createdAt: '2026-11-18T10:00:00Z',
    }],
  })

  await page.goto('/')
  const nav = page.getByRole('navigation', { name: 'Main navigation' })
  await expect(nav.getByRole('link', { name: 'AI Chat' })).toHaveCount(0)

  await page.goto('/ai-chat')
  await expect(page).toHaveURL(/\/$/)

  await page.goto('/vulnerabilities')
  await expect(page.getByRole('button', { name: /Explain/ })).toHaveCount(0)

  await nav.getByRole('link', { name: 'Settings' }).click()
  await expect(page).toHaveURL(/\/settings$/)
  await page.getByRole('tab', { name: 'AI' }).click()
  await expect(page).toHaveURL(/\/settings\/ai$/)

  await selectOption(page, page, 'Provider mode', 'OpenAI-compatible endpoint')
  await page.getByLabel('Endpoint URL').fill('https://llm.example.com/v1')
  await page.getByLabel('Pinned model ID').fill('gpt-4o-mini')
  await page.getByRole('button', { name: 'Test connection' }).click()
  await expect(page.getByText('Connection succeeded (42 ms)')).toBeVisible()

  await page.getByRole('button', { name: 'Save AI settings' }).click()
  await expect(nav.getByRole('link', { name: 'AI Chat' })).toBeVisible()

  await nav.getByRole('link', { name: 'AI Chat' }).click()
  await expect(page).toHaveURL(/\/ai-chat$/)
  await expect(page.getByText('Endpoint: llm.example.com')).toBeVisible()
  await expect(page.getByText('gpt-4o-mini', { exact: true })).toBeVisible()

  await nav.getByRole('link', { name: 'Vulnerabilities' }).click()
  await page.getByRole('button', { name: 'Explain CVE-2026-0001' }).click()
  const detailSheet = page.getByRole('dialog')
  await expect(detailSheet.getByText('AI-generated advisory')).toBeVisible()
  await expect(detailSheet.getByText('Advisory explanation: upgrade OpenSSL to 3.0.12.')).toBeVisible()
  await expect(detailSheet.getByText('OpenSSL buffer overflow advisory detail')).toBeVisible()
})

test('admin user creation and member read-only gating across Users and Settings', async ({ page }) => {
  await stubApi(page, {
    users: [{
      id: '1',
      username: 'admin',
      email: 'admin@acme.test',
      role: 'ADMIN',
      status: 'ACTIVE',
      hasPassword: true,
      authSources: ['LOCAL'],
      lastLoginAt: '2026-11-22T09:00:00Z',
      createdAt: '2026-11-20T08:00:00Z',
      updatedAt: '2026-11-22T09:00:00Z',
    }],
  })

  await page.goto('/users')
  await expect(page.getByRole('cell', { name: 'admin@acme.test', exact: true })).toBeVisible()
  await page.getByRole('button', { name: 'New user' }).first().click()
  const sheet = page.getByRole('dialog')
  await sheet.getByLabel('Username').fill('ada')
  await sheet.getByLabel('Email').fill('ada@acme.test')
  await sheet.locator('#user-password').fill('correct-horse-battery-staple')
  await sheet.getByRole('button', { name: 'New user' }).click()

  await expect(page.getByRole('cell', { name: 'ada', exact: true })).toBeVisible()
  await expect(page.getByRole('cell', { name: 'ada@acme.test', exact: true })).toBeVisible()

  // Member context hides Users nav, redirects /users, and locks Settings forms
  await page.unrouteAll()
  await stubApi(page, {
    session: {
      username: 'ada',
      role: 'MEMBER',
      authSource: 'LOCAL',
      hasPassword: true,
      email: 'ada@acme.test',
    },
  })

  await page.goto('/users')
  await expect(page).toHaveURL(/\/$/)
  const nav = page.getByRole('navigation', { name: 'Main navigation' })
  await expect(nav.getByRole('link', { name: 'Users' })).toHaveCount(0)
  await expect(nav.getByRole('link', { name: 'Account' })).toBeVisible()

  await nav.getByRole('link', { name: 'Settings' }).click()
  await expect(page.getByText('Only administrators can modify General, Reports and AI Provider settings.')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Save general settings' })).toBeDisabled()
  await page.getByRole('tab', { name: 'AI' }).click()
  await expect(page.getByRole('button', { name: 'Save AI settings' })).toBeDisabled()
})

test('organizes Settings into tabs and preserves an unsaved AI draft', async ({ page }) => {
  await stubApi(page)
  await page.goto('/settings')

  const tabs = page.getByRole('tablist', { name: 'Settings' })
  const activePanels = page.locator('[role="tabpanel"][data-state="active"]:visible')
  const visibleInactivePanels = page.locator('[role="tabpanel"][data-state="inactive"]:visible')
  const expectOnlyActiveSettingsPanelVisible = async () => {
    await expect(activePanels).toHaveCount(1)
    await expect(visibleInactivePanels).toHaveCount(0)
  }

  await expect(tabs.getByRole('tab')).toHaveCount(4)
  await expectOnlyActiveSettingsPanelVisible()
  await tabs.getByRole('tab', { name: 'AI' }).click()
  await expect(page).toHaveURL(/\/settings\/ai$/)
  await expectOnlyActiveSettingsPanelVisible()
  await expect(activePanels).toContainText('AI Provider')
  await selectOption(page, page, 'Provider mode', 'OpenAI-compatible endpoint')
  await page.getByLabel('Endpoint URL').fill('https://draft.example.com/v1')

  await tabs.getByRole('tab', { name: 'API keys' }).click()
  await expect(page).toHaveURL(/\/settings\/api-keys$/)
  await expectOnlyActiveSettingsPanelVisible()
  await expect(activePanels).toContainText('Admin API Keys & MCP Access')
  await tabs.getByRole('tab', { name: 'AI' }).click()
  await expect(page).toHaveURL(/\/settings\/ai$/)
  await expectOnlyActiveSettingsPanelVisible()
  await expect(activePanels).toContainText('AI Provider')
  await expect(page.getByLabel('Endpoint URL')).toHaveValue('https://draft.example.com/v1')

  await tabs.getByRole('tab', { name: 'General' }).click()
  await expect(page).toHaveURL(/\/settings\/general$/)
  await expectOnlyActiveSettingsPanelVisible()
  await expect(activePanels).toContainText('Appearance')
  await expect(activePanels).toContainText('Read-only runtime status for this TIDECHECK workspace.')

  await page.goBack()
  await expect(page).toHaveURL(/\/settings\/ai$/)
  await expectOnlyActiveSettingsPanelVisible()
  await expect(tabs.getByRole('tab', { name: 'AI' })).toHaveAttribute('aria-selected', 'true')

  await page.goto('/settings/api-keys')
  await expect(tabs.getByRole('tab', { name: 'API keys' })).toHaveAttribute(
    'aria-selected',
    'true',
  )
  await expectOnlyActiveSettingsPanelVisible()

  await page.goto('/settings/appearance')
  await expect(page).toHaveURL(/\/settings\/general$/)
  await expect(tabs.getByRole('tab', { name: 'General' })).toHaveAttribute(
    'aria-selected',
    'true',
  )
  await expectOnlyActiveSettingsPanelVisible()
})

test('self-service password and profile changes keep session and login renders SSO when enabled', async ({ page }) => {
  await stubApi(page)
  await page.goto('/account')
  await expect(page.getByText('admin@acme.test')).toBeVisible()

  await page.locator('#account-display-name').fill('Admin Operator')
  await page.locator('#account-email').fill('admin.updated@acme.test')
  await page.getByRole('button', { name: 'Save profile' }).click()
  await expect(page.getByText('Profile updated.')).toBeVisible()
  await expect(page.getByText('Admin Operator')).toBeVisible()
  await expect(page.getByText('admin.updated@acme.test')).toBeVisible()

  await page.locator('#account-current-password').fill('old-password-123')
  await page.locator('#account-new-password').fill('new-password-456')
  await page.locator('#account-confirm-password').fill('new-password-456')
  await page.getByRole('button', { name: 'Update password' }).click()
  await expect(page.getByText('Password updated. Other sessions have been signed out.')).toBeVisible()
  await expect(page).toHaveURL(/\/account$/)

  await page.unrouteAll()
  await stubApi(page, {
    session: null,
    authConfig: { ssoEnabled: true, providerName: 'Acme SSO' },
  })
  await page.goto('/login?error=not_provisioned')
  await expect(
    page.getByText('Your identity is not provisioned for TIDECHECK. Contact an administrator.'),
  ).toBeVisible()
  const ssoLink = page.getByRole('link', { name: 'Continue with Acme SSO' })
  await expect(ssoLink).toBeVisible()
  await expect(ssoLink).toHaveAttribute('href', '/api/auth/oidc/login')
})

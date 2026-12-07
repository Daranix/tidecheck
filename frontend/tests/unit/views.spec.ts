// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { apiFetch, ApiError } from '@/api/client'
import RegistryCatalogSheet from '@/components/registries/RegistryCatalogSheet.vue'
import ScheduleFormSheet from '@/components/schedules/ScheduleFormSheet.vue'
import AppShell from '@/layouts/AppShell.vue'
import { useAuthStore } from '@/stores/auth'
import { useSettingsStore } from '@/stores/settings'
import AccountView from '@/views/AccountView.vue'
import ApiDocsView from '@/views/ApiDocsView.vue'
import ImagesView from '@/views/ImagesView.vue'
import LoginView from '@/views/LoginView.vue'
import CodeFindingsView from '@/views/CodeFindingsView.vue'
import CodeRepositoryDetailView from '@/views/CodeRepositoryDetailView.vue'
import RegistriesView from '@/views/RegistriesView.vue'
import RegistryDetailView from '@/views/RegistryDetailView.vue'
import ScheduledScansView from '@/views/ScheduledScansView.vue'
import UsersView from '@/views/UsersView.vue'
import VulnerabilitiesView from '@/views/VulnerabilitiesView.vue'
import { createTestI18n } from '../support/i18n'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return {
    ...actual,
    apiFetch: vi.fn(),
  }
})

const mockedApiFetch = vi.mocked(apiFetch)

function makeRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', name: 'dashboard', component: { template: '<div />' } },
      { path: '/login', name: 'login', component: { template: '<div />' } },
      { path: '/images', name: 'images', component: { template: '<div />' } },
      { path: '/images/:id', name: 'image-detail', component: { template: '<div />' } },
      { path: '/vulnerabilities', name: 'vulnerabilities', component: { template: '<div />' } },
      { path: '/registries', name: 'registries', component: { template: '<div />' } },
      { path: '/registries/:id', name: 'registry-detail', component: { template: '<div />' } },
      { path: '/code-repositories', name: 'code-repositories', component: { template: '<div />' } },
      {
        path: '/code-repositories/:id',
        name: 'code-repository-detail',
        component: { template: '<div />' },
      },
      {
        path: '/code-repositories/:id/scan/:scanId/findings',
        name: 'code-findings',
        component: { template: '<div />' },
      },
      {
        path: '/code-repositories/:id/scan/:scanId/file/:pathMatch(.*)*',
        name: 'code-file',
        component: { template: '<div />' },
      },
      { path: '/scheduled-scans', name: 'scheduled-scans', component: { template: '<div />' } },
      { path: '/ai-chat', name: 'ai-chat', component: { template: '<div />' } },
      { path: '/settings', name: 'settings', component: { template: '<div />' } },
      { path: '/api-docs', name: 'api-docs', component: ApiDocsView },
      { path: '/account', name: 'account', component: { template: '<div />' } },
      { path: '/users', name: 'users', component: { template: '<div />' } },
    ],
  })
}

describe('Views and AppShell', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
    vi.stubGlobal(
      'matchMedia',
      vi.fn().mockImplementation(() => ({
        matches: false,
        media: '(prefers-color-scheme: dark)',
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
      })),
    )
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('mounts LoginView, displays invalid credential alert, SSO button, and error mapping', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/login?expired=1&error=not_provisioned')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/auth/config') {
        return { ssoEnabled: true, providerName: 'Company SSO' }
      }
      throw new ApiError(401, 'unauthorized')
    })

    const wrapper = mount(LoginView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.find('[data-slot="tidecheck-logo"]').exists()).toBe(true)
    expect(wrapper.text()).toContain('TIDECHECK')
    expect(wrapper.text()).toContain(
      'Your identity is not provisioned for TIDECHECK. Contact an administrator.',
    )
    const ssoAnchor = wrapper.find('a[href="/api/auth/oidc/login"]')
    expect(ssoAnchor.exists()).toBe(true)
    expect(ssoAnchor.text()).toContain('Continue with Company SSO')

    const userInput = wrapper.get('#username')
    const passInput = wrapper.get('#password')
    await userInput.setValue('admin')
    await userInput.trigger('input')
    await passInput.setValue('wrong-pass')
    await passInput.trigger('input')
    await wrapper.get('form').trigger('submit')

    await vi.waitFor(() => {
      expect(wrapper.find('[role="alert"]').text()).toContain('Invalid username or password')
    })

    // Hides SSO anchor when ssoEnabled is false and maps account_disabled / sso errors
    setActivePinia(createPinia())
    const disabledAccountRouter = makeRouter()
    await disabledAccountRouter.push('/login?error=account_disabled')
    await disabledAccountRouter.isReady()
    mockedApiFetch.mockResolvedValue({ ssoEnabled: true, providerName: 'Company SSO' })
    const accountDisabledWrapper = mount(LoginView, {
      global: { plugins: [i18n, disabledAccountRouter] },
    })
    await flushPromises()
    expect(accountDisabledWrapper.text()).toContain(
      'Your account is disabled. Contact an administrator.',
    )

    setActivePinia(createPinia())
    mockedApiFetch.mockResolvedValue({ ssoEnabled: false, providerName: 'Single sign-on' })
    await router.push('/login?error=sso')
    const disabledWrapper = mount(LoginView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()
    expect(disabledWrapper.find('a[href="/api/auth/oidc/login"]').exists()).toBe(false)
    expect(disabledWrapper.text()).toContain(
      'Single sign-on failed. Try again or sign in with local credentials.',
    )
  })

  it('renders AppShell sidebar navigation based on role and AI provider settings', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/')
    await router.isReady()

    const auth = useAuthStore()
    auth.username = 'admin'
    auth.role = 'ADMIN'
    auth.initialized = true

    mockedApiFetch.mockResolvedValue({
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
    })

    const adminWrapper = mount(AppShell, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(adminWrapper.find('[data-slot="tidecheck-logo"]').exists()).toBe(true)
    expect(adminWrapper.text()).toContain('TIDECHECK')
    expect(adminWrapper.text()).toContain('Dashboard')
    expect(adminWrapper.text()).toContain('Images')
    expect(adminWrapper.text()).toContain('Vulnerabilities')
    expect(adminWrapper.text()).toContain('Repositories')
    expect(adminWrapper.text()).toContain('Scheduled Scans')
    expect(adminWrapper.text()).toContain('Settings')
    expect(adminWrapper.text()).toContain('API Documentation')
    expect(adminWrapper.text()).toContain('Account')
    expect(adminWrapper.text()).toContain('Users')
    expect(adminWrapper.text()).not.toContain('AI Chat')

    // Member with AI enabled sees AI Chat + Settings + Account, not Users
    setActivePinia(createPinia())
    const memberAuth = useAuthStore()
    memberAuth.username = 'ada'
    memberAuth.role = 'MEMBER'
    memberAuth.initialized = true

    mockedApiFetch.mockResolvedValue({
      general: { defaultScanners: ['trivy'] },
      ai: {
        mode: 'openai-compatible',
        endpoint: 'https://llm.example.com/v1',
        endpointHost: 'llm.example.com',
        modelId: 'gpt-4o-mini',
        apiKeyConfigured: false,
        reasoningEffort: 'medium',
        requireConfirmation: false,
      },
      capabilities: { aiChat: true, findingExplanation: true },
      updatedBy: 'admin',
      updatedAt: '2026-11-22T10:00:00Z',
    })

    const memberWrapper = mount(AppShell, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(memberWrapper.text()).toContain('AI Chat')
    expect(memberWrapper.text()).toContain('Settings')
    expect(memberWrapper.text()).toContain('API Documentation')
    expect(memberWrapper.text()).toContain('Account')
    expect(memberWrapper.text()).not.toContain('Users')

    const apiDocsWrapper = mount(ApiDocsView, { global: { plugins: [i18n, router] } })
    await flushPromises()
    expect(apiDocsWrapper.text()).toContain('API Documentation')
    expect(apiDocsWrapper.get('iframe').attributes('src')).toBe('/q/swagger-ui/')
    expect(apiDocsWrapper.find('a[href="/q/openapi?format=json"]').exists()).toBe(true)
    expect(apiDocsWrapper.find('a[href="/q/openapi?format=yaml"]').exists()).toBe(true)
  })

  it('mounts UsersView with rows and hides self-destructive actions on current admin row', async () => {
    const i18n = createTestI18n('en')
    const auth = useAuthStore()
    auth.username = 'admin'
    auth.role = 'ADMIN'
    auth.initialized = true

    mockedApiFetch.mockResolvedValue({
      items: [
        {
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
        },
        {
          id: '2',
          username: 'ada',
          email: 'ada@acme.test',
          role: 'MEMBER',
          status: 'ACTIVE',
          hasPassword: false,
          authSources: ['OIDC'],
          lastLoginAt: null,
          createdAt: '2026-11-21T08:00:00Z',
          updatedAt: '2026-11-21T08:00:00Z',
        },
      ],
      totalItems: 2,
      totalPages: 1,
      page: 1,
      size: 100,
    })

    const wrapper = mount(UsersView, {
      global: { plugins: [i18n] },
    })
    await flushPromises()

    const rows = wrapper.findAll('tbody tr')
    expect(rows).toHaveLength(2)

    const adminRow = rows[0]!
    const adaRow = rows[1]!

    expect(adminRow.text()).toContain('admin')
    expect(adminRow.text()).toContain('Current session')
    expect(adminRow.text()).not.toContain('Reset password')
    expect(adminRow.text()).not.toContain('Disable')
    expect(adminRow.find('button[aria-label="Delete"]').exists()).toBe(false)

    expect(adaRow.text()).toContain('ada')
    expect(adaRow.text()).toContain('SSO only')
    expect(adaRow.text()).toContain('Reset password')
    expect(adaRow.text()).toContain('Disable')
    expect(adaRow.find('button[aria-label="Delete"]').exists()).toBe(true)
  })

  it('mounts AccountView with ChangePasswordForm when hasPassword=true, alert when false, and allows updating name and email', async () => {
    const i18n = createTestI18n('en')
    const auth = useAuthStore()
    auth.username = 'admin'
    auth.displayName = 'Admin User'
    auth.role = 'ADMIN'
    auth.authSource = 'LOCAL'
    auth.hasPassword = true
    auth.email = 'admin@acme.test'

    mockedApiFetch.mockResolvedValueOnce({
      username: 'admin',
      displayName: 'Grace Hopper',
      role: 'ADMIN',
      authSource: 'LOCAL',
      hasPassword: true,
      email: 'grace@acme.test',
    })

    const localWrapper = mount(AccountView, {
      global: { plugins: [i18n] },
    })
    await flushPromises()
    expect(localWrapper.find('#account-current-password').exists()).toBe(true)
    expect(localWrapper.text()).toContain('Admin User')
    expect(localWrapper.text()).toContain('admin@acme.test')

    const nameInput = localWrapper.get('#account-display-name')
    const emailInput = localWrapper.get('#account-email')
    await nameInput.setValue('Grace Hopper')
    await nameInput.trigger('input')
    await emailInput.setValue('grace@acme.test')
    await emailInput.trigger('input')

    const forms = localWrapper.findAll('form')
    await forms[0]!.trigger('submit')
    await vi.waitFor(() => {
      expect(mockedApiFetch).toHaveBeenCalledWith('/auth/profile', {
        method: 'PATCH',
        body: JSON.stringify({
          displayName: 'Grace Hopper',
          email: 'grace@acme.test',
        }),
      })
    })
    expect(auth.displayName).toBe('Grace Hopper')
    expect(auth.email).toBe('grace@acme.test')

    mockedApiFetch.mockRejectedValueOnce(new ApiError(409, 'email already in use'))
    await forms[0]!.trigger('submit')
    await vi.waitFor(() => {
      expect(localWrapper.text()).toContain('Email address is already in use.')
    })

    auth.authSource = 'OIDC'
    auth.hasPassword = false
    await flushPromises()
    expect(localWrapper.find('#account-current-password').exists()).toBe(false)
    expect(localWrapper.text()).toContain('managed by your identity provider')
    expect(localWrapper.find('#account-display-name').exists()).toBe(true)
  })

  it('mounts ImagesView with populated rows', async () => {
    const i18n = createTestI18n('en')
    mockedApiFetch.mockResolvedValue({
      items: [
        {
          id: '1',
          reference: 'ghcr.io/tidecheck/sample:1.0',
          digest: 'sha256:1234567890abcdef',
          sourceType: 'REGISTRY',
          architecture: 'amd64',
          sizeBytes: 5_242_880,
          status: 'ACTIVE',
          createdAt: '2026-11-18T10:00:00Z',
        },
      ],
      totalItems: 1,
      totalPages: 1,
      page: 1,
      size: 100,
    })

    const router = makeRouter()
    await router.push('/images')
    await router.isReady()
    const wrapper = mount(ImagesView, { global: { plugins: [i18n, router] } })
    await flushPromises()

    expect(wrapper.text()).toContain('ghcr.io/tidecheck/sample:1.0')
    expect(wrapper.text()).toContain('5.0 MB')
  })

  it('mounts VulnerabilitiesView and toggles Explain action based on findingExplanation capability', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path.startsWith('/findings')) {
        return [
          {
            id: '5',
            scanJobId: '1',
            scanner: 'trivy',
            vulnId: 'CVE-2026-1000',
            severity: 'CRITICAL',
            component: 'openssl',
            version: '3.0.1',
            detail: 'Details',
            status: 'OPEN',
            createdAt: '2026-11-18T10:00:00Z',
          },
        ]
      }
      return []
    })

    const settings = useSettingsStore()
    settings.data = {
      ...settings.data,
      capabilities: { aiChat: false, findingExplanation: false },
    }

    const wrapper = mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.find('search').exists()).toBe(true)
    expect(wrapper.text()).toContain('CVE-2026-1000')
    expect(wrapper.text()).toContain('openssl@3.0.1')
    expect(wrapper.find('button[aria-label="Explain CVE-2026-1000"]').exists()).toBe(false)

    settings.data = {
      ...settings.data,
      capabilities: { aiChat: true, findingExplanation: true },
    }
    await flushPromises()
    const explainBtn = wrapper.find('button[aria-label="Explain CVE-2026-1000"]')
    expect(explainBtn.exists()).toBe(true)

    const encoder = new TextEncoder()
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        new Response(
          new ReadableStream({
            start(controller) {
              controller.enqueue(encoder.encode('Patch OpenSSL to 3.0.12.'))
              controller.close()
            },
          }),
          { status: 200 },
        ),
      ),
    )

    await explainBtn.trigger('click')
    await flushPromises()

    expect(document.body.textContent).toContain('AI-generated advisory')
    expect(document.body.textContent).toContain('Patch OpenSSL to 3.0.12.')
    expect(document.body.textContent).toContain('Details')
  })

  it('applies route query filters on initial VulnerabilitiesView mount', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities?severity=CRITICAL')
    await router.isReady()

    mockedApiFetch.mockResolvedValue([])

    mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(
      mockedApiFetch.mock.calls.some(([path]) =>
        typeof path === 'string'
        && path.startsWith('/findings')
        && new URLSearchParams(path.split('?')[1]).get('severity') === 'CRITICAL',
      ),
    ).toBe(true)
  })

  it('renders the Images tab with last scan status and failure reason', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities?tab=images')
    await router.isReady()

    const failedJob = {
      id: '42',
      imageId: '1',
      imageReference: 'ghcr.io/tidecheck/api:1.4.0',
      scheduleId: null,
      status: 'FAILED',
      scanners: ['trivy', 'grype'],
      triggeredBy: 'scheduler',
      errorMessage: 'trivy: exit code 1 | grype: database download failed',
      createdAt: '2026-11-18T10:00:00Z',
      startedAt: '2026-11-18T10:00:01Z',
      finishedAt: '2026-11-18T10:02:11Z',
    }

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/scans/overview') {
        return {
          items: [{
            imageId: '1',
            reference: 'ghcr.io/tidecheck/api:1.4.0',
            architecture: 'amd64',
            sourceType: 'REGISTRY',
            scanCount: 3,
            lastJob: failedJob,
          }],
          totalItems: 1,
          totalPages: 1,
          page: 1,
          size: 100,
        }
      }
      return []
    })

    const wrapper = mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(mockedApiFetch).toHaveBeenCalledWith('/scans/overview', {
      signal: expect.any(AbortSignal),
    })
    expect(wrapper.text()).toContain('ghcr.io/tidecheck/api:1.4.0')
    expect(wrapper.text()).toContain('Failed')
    expect(wrapper.text()).toContain('trivy: exit code 1')
    expect(wrapper.find('[title="trivy: exit code 1 | grype: database download failed"]').exists()).toBe(true)
  })

  it('switches between Findings and Images tabs and keeps the route query', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities?severity=HIGH')
    await router.isReady()

    mockedApiFetch.mockResolvedValue([])

    const wrapper = mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const imagesTab = wrapper.findAll('[role="tab"]').find((tab) => tab.text() === 'Images')
    expect(imagesTab).toBeTruthy()
    await imagesTab!.trigger('mousedown')
    await flushPromises()

    expect(router.currentRoute.value.query).toEqual({ severity: 'HIGH', tab: 'images' })
    expect(wrapper.text()).toContain('Latest scan per tracked image')

    const findingsTab = wrapper.findAll('[role="tab"]').find((tab) => tab.text() === 'Findings')
    await findingsTab!.trigger('mousedown')
    await flushPromises()

    expect(router.currentRoute.value.query).toEqual({ severity: 'HIGH' })
    expect(wrapper.find('search').exists()).toBe(true)
  })

  it('filters the scan overview by outcome', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities?tab=images')
    await router.isReady()

    const baseJob = {
      id: '1',
      imageId: '1',
      imageReference: 'ghcr.io/acme/api:1.4.0',
      scheduleId: null,
      status: 'FAILED',
      scanners: ['trivy'],
      triggeredBy: 'scheduler',
      errorMessage: 'trivy: exit code 1',
      createdAt: '2026-11-18T10:00:00Z',
      startedAt: '2026-11-18T10:00:01Z',
      finishedAt: '2026-11-18T10:02:11Z',
    }

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/scans/overview') {
        return {
          items: [{
            imageId: '1',
            reference: 'ghcr.io/acme/api:1.4.0',
            architecture: 'amd64',
            sourceType: 'REGISTRY',
            scanCount: 1,
            lastJob: baseJob,
          },
          {
            imageId: '2',
            reference: 'ghcr.io/acme/worker:2.0.1',
            architecture: 'arm64',
            sourceType: 'ARCHIVE',
            scanCount: 2,
            lastJob: { ...baseJob, id: '2', status: 'COMPLETED', errorMessage: null },
          },
          {
            imageId: '3',
            reference: 'alpine:3.20',
            architecture: 'amd64',
            sourceType: 'REGISTRY',
            scanCount: 0,
            lastJob: null,
          }],
          totalItems: 3,
          totalPages: 1,
          page: 1,
          size: 100,
        }
      }
      return []
    })

    const wrapper = mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const summary = wrapper.get('[role="group"]')
    expect(summary.text()).toContain('All images')

    const failing = summary.findAll('button').find((button) => button.text().includes('Failing'))
    await failing!.trigger('click')
    await flushPromises()

    expect(failing!.attributes('aria-pressed')).toBe('true')
    expect(wrapper.text()).toContain('ghcr.io/acme/api:1.4.0')
    expect(wrapper.text()).not.toContain('ghcr.io/acme/worker:2.0.1')
    expect(wrapper.text()).not.toContain('alpine:3.20')

    const never = summary.findAll('button').find((button) => button.text().includes('Never scanned'))
    await never!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('alpine:3.20')
    expect(wrapper.text()).not.toContain('ghcr.io/acme/api:1.4.0')
  })

  it('loads scan history when the history action is used', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities?tab=images')
    await router.isReady()

    const job = {
      id: '42',
      imageId: '1',
      imageReference: 'ghcr.io/tidecheck/api:1.4.0',
      scheduleId: null,
      status: 'FAILED',
      scanners: ['trivy'],
      triggeredBy: 'scheduler',
      errorMessage: 'trivy: exit code 1',
      createdAt: '2026-11-18T10:00:00Z',
      startedAt: '2026-11-18T10:00:01Z',
      finishedAt: '2026-11-18T10:02:11Z',
    }

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/scans/overview') {
        return {
          items: [{
            imageId: '1',
            reference: 'ghcr.io/tidecheck/api:1.4.0',
            architecture: 'amd64',
            sourceType: 'REGISTRY',
            scanCount: 1,
            lastJob: job,
          }],
          totalItems: 1,
          totalPages: 1,
          page: 1,
          size: 100,
        }
      }
      if (path.startsWith('/scans?imageId=')) {
        return [job]
      }
      return []
    })

    const wrapper = mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const historyButton = wrapper
      .findAll('button')
      .find((button) => (button.attributes('aria-label') ?? '').startsWith('Open scan history'))
    expect(historyButton).toBeTruthy()
    await historyButton!.trigger('click')
    await flushPromises()

    expect(mockedApiFetch).toHaveBeenCalledWith('/scans?imageId=1&limit=100', {
      signal: expect.any(AbortSignal),
    })
    expect(document.body.textContent).toContain('Scan failed')
  })

  it('mounts RegistriesView and ScheduledScansView with API data', async () => {
    const i18n = createTestI18n('en')
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/registries') {
        return {
          items: [{
            id: '1',
            name: 'prod-ghcr',
            url: 'https://ghcr.io',
            registryType: 'GHCR',
            credentialFingerprint: 'abc123456789xyz',
            createdAt: '2026-11-18T10:00:00Z',
          }],
          totalItems: 1,
          totalPages: 1,
          page: 1,
          size: 100,
        }
      }
      if (path === '/registries/types') {
        return ['GHCR', 'GENERIC']
      }
      if (path === '/schedules') {
        return [
          {
            id: '2',
            name: 'nightly',
            imageId: '1',
            cron: '0 3 * * *',
            scanners: ['trivy'],
            enabled: true,
            nextRunAt: '2026-11-19T03:00:00Z',
            lastRunAt: null,
          },
          {
            id: '3',
            name: 'fleet-nightly',
            imageId: null,
            cron: '0 4 * * *',
            scanners: ['grype'],
            enabled: true,
            nextRunAt: '2026-11-19T04:00:00Z',
            lastRunAt: null,
          },
        ]
      }
      if (path === '/images') {
        return [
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
        ]
      }
      return []
    })

    const router = makeRouter()
    await router.push('/registries')
    await router.isReady()
    const reposWrapper = mount(RegistriesView, { global: { plugins: [i18n, router] } })
    const schedWrapper = mount(ScheduledScansView, { global: { plugins: [i18n, router] } })
    await flushPromises()

    expect(reposWrapper.text()).toContain('prod-ghcr')
    expect(reposWrapper.text()).toContain('GitHub Container Registry')
    expect(schedWrapper.text()).toContain('nightly')
    expect(schedWrapper.text()).toContain('alpine:3.20')
    expect(schedWrapper.text()).toContain('fleet-nightly')
    expect(schedWrapper.text()).toContain('All images')
  })

  it('runs code analysis for a code repository and opens findings as route links', async () => {
    const i18n = createTestI18n('en')
    const repository = {
      id: '1',
      name: 'checkout-service',
      gitUrl: 'https://github.com/acme/service.git',
      branch: 'main',
      credentialFingerprint: null,
      createdAt: '2026-11-18T10:00:00Z',
      latestAnalysis: {
        jobId: '44',
        status: 'COMPLETED',
        finishedAt: '2026-11-18T10:05:00Z',
        totalFindings: 1,
        severityCounts: { HIGH: 1 },
      },
    }
    const queuedJob = {
      id: '44',
      status: 'QUEUED',
      branch: 'main',
      commit: null,
      startedAt: null,
      finishedAt: null,
      errorMessage: null,
      findingCounts: {},
    }
    const completedJob = {
      ...queuedJob,
      status: 'COMPLETED',
      findingCounts: { HIGH: 1 },
    }
    mockedApiFetch.mockImplementation(async (path: string, init?: RequestInit) => {
      if (path === '/code-repositories' || path.startsWith('/code-repositories?')) return [repository]
      if (path === '/code-repositories/1/code-analysis' && init?.method === 'POST') return queuedJob
      if (path === '/code-repositories/1/code-analysis/summary') {
        return {
          latestJob: completedJob,
          job: completedJob,
          inventory: {
            fileCount: 1,
            lineCount: 120,
            truncated: false,
            languages: [{ language: 'TypeScript', files: 1, lines: 120 }],
            files: [
              {
                path: 'src/server.ts',
                language: 'TypeScript',
                lines: 120,
                findingCounts: { HIGH: 1 },
              },
            ],
          },
        }
      }
      if (path.startsWith('/code-repositories/1/code-analysis?')) {
        return {
          items: [completedJob],
          totalItems: 1,
          totalPages: 1,
          page: 1,
          size: 100,
        }
      }
      if (path === '/code-repositories/1/code-analysis/44') {
        return {
          job: completedJob,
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
        }
      }
      return []
    })

    const router = makeRouter()
    await router.push('/code-repositories/1')
    await router.isReady()
    const wrapper = mount(CodeRepositoryDetailView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('checkout-service')
    expect(wrapper.text()).toContain('https://github.com/acme/service.git')

    await wrapper.get('button[aria-label="Analyze code"]').trigger('click')
    await flushPromises()
    expect(mockedApiFetch).toHaveBeenCalledWith('/code-repositories/1/code-analysis', {
      method: 'POST',
    })

    await wrapper.get('[data-testid="file-tree-toggle-src"]').trigger('click')
    expect(wrapper.get('[data-testid="file-tree-file-src/server.ts"]').text()).toContain('server.ts')

    await wrapper.get('[data-testid="detail-tab-analyses"]').trigger('mousedown')
    await flushPromises()

    const findingsLink = wrapper.get('[data-testid="analysis-findings-44"]')
    expect(findingsLink.attributes('href')).toBe('/code-repositories/1/scan/44/findings')
    await findingsLink.trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('code-findings')
    expect(router.currentRoute.value.params.scanId).toBe('44')

    const findingsWrapper = mount(CodeFindingsView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(findingsWrapper.get('[data-testid="code-findings-page"]')).toBeTruthy()
    expect(findingsWrapper.get('[data-testid="findings-count"]').text()).toContain('1')
    expect(findingsWrapper.get('[data-testid="finding-card-77"]').text()).toContain(
      'javascript.lang.security.audit.eval-detected',
    )
    expect(findingsWrapper.get('[data-testid="finding-snippet-77"]').text()).toContain('eval(input)')

    await findingsWrapper.get('[data-testid="findings-filter-high"]').trigger('click')
    expect(findingsWrapper.findAll('[data-testid^="finding-card-"]')).toHaveLength(1)

    await findingsWrapper.get('[data-testid="findings-search"]').setValue('no-such-rule')
    expect(findingsWrapper.get('[data-testid="findings-filter-empty"]')).toBeTruthy()

    findingsWrapper.unmount()
    wrapper.unmount()
  })

  it('renders a registry detail with its associated images', async () => {
    const i18n = createTestI18n('en')
    const registry = {
      id: '1',
      name: 'prod-ghcr',
      url: 'https://ghcr.io',
      registryType: 'GHCR',
      credentialFingerprint: 'abc123456789xyz',
      createdAt: '2026-11-18T10:00:00Z',
    }
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/registries' || path.startsWith('/registries?')) return [registry]
      if (path.startsWith('/images?')) {
        return [{
          id: '3',
          reference: 'ghcr.io/acme/api:1.0',
          digest: null,
          sourceType: 'REGISTRY',
          architecture: 'amd64',
          sizeBytes: null,
          status: 'ACTIVE',
          createdAt: '2026-11-18T10:00:00Z',
        }]
      }
      if (path.startsWith('/scans/overview?')) return []
      return []
    })

    const router = makeRouter()
    await router.push('/registries/1')
    await router.isReady()
    const wrapper = mount(RegistryDetailView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('prod-ghcr')
    expect(wrapper.text()).toContain('Associated images')
    expect(wrapper.text()).toContain('ghcr.io/acme/api:1.0')
    wrapper.unmount()
  })

  it('defaults ScheduleFormSheet to All images and filters images inside ScheduleImagePickerDialog', async () => {
    const i18n = createTestI18n('en')
    const { useImagesStore } = await import('@/stores/images')
    const imagesStore = useImagesStore()
    mockedApiFetch.mockResolvedValue([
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
        sourceType: 'ARCHIVE',
        architecture: 'arm64',
        sizeBytes: null,
        status: 'ACTIVE',
        createdAt: '2026-11-18T10:05:00Z',
      },
    ])
    await imagesStore.load()

    const wrapper = mount(ScheduleFormSheet, {
      props: { open: true, schedule: null },
      global: { plugins: [i18n] },
    })
    await flushPromises()

    const trigger = document.body.querySelector('#schedule-image') as HTMLButtonElement | null
    expect(trigger).toBeTruthy()
    expect(trigger!.textContent).toContain('All images')

    trigger!.click()
    await flushPromises()

    expect(document.body.textContent).toContain('Select target image')
    expect(document.body.querySelector('[data-testid="schedule-image-option-all"]')).toBeTruthy()

    const searchInput = document.body.querySelector('#schedule-image-search') as HTMLInputElement | null
    expect(searchInput).toBeTruthy()
    searchInput!.value = 'nginx'
    searchInput!.dispatchEvent(new Event('input'))
    await flushPromises()

    expect(document.body.querySelector('[data-testid="schedule-image-option-1"]')).toBeFalsy()
    const nginxOption = document.body.querySelector('[data-testid="schedule-image-option-2"]') as HTMLButtonElement | null
    expect(nginxOption).toBeTruthy()

    nginxOption!.click()
    await flushPromises()

    expect(trigger!.textContent).toContain('nginx:1.27')
    wrapper.unmount()
  })

  it('filters already-added images out of RegistryCatalogSheet discovery', async () => {
    const i18n = createTestI18n('en')
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/images') {
        return {
          items: [{
            id: '1',
            reference: 'ghcr.io/tidecheck/already-added:1.0',
            digest: null,
            sourceType: 'REGISTRY',
            architecture: 'amd64',
            sizeBytes: null,
            status: 'ACTIVE',
            createdAt: '2026-11-18T10:00:00Z',
          }],
          totalItems: 1,
          totalPages: 1,
          page: 1,
          size: 100,
        }
      }
      if (path === '/registries/1/catalog') {
        return {
          images: [
            'ghcr.io/tidecheck/already-added:1.0',
            'ghcr.io/tidecheck/brand-new:2.0',
          ],
          message: 'Discovered 2 image(s)',
        }
      }
      return []
    })

    mount(RegistryCatalogSheet, {
      props: {
        open: true,
        registry: {
          id: '1',
          name: 'prod-ghcr',
          url: 'https://ghcr.io',
          registryType: 'GHCR',
          credentialFingerprint: 'abc',
          createdAt: '2026-11-18T10:00:00Z',
        },
      },
      global: { plugins: [i18n] },
    })
    await flushPromises()

    expect(document.body.textContent).not.toContain('ghcr.io/tidecheck/already-added:1.0')
    expect(document.body.textContent).toContain('ghcr.io/tidecheck/brand-new')
    expect(document.body.textContent).toContain('Select all (1)')
  })
})

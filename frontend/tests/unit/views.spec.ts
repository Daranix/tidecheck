// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { apiFetch, ApiError } from '@/api/client'
import AppShell from '@/layouts/AppShell.vue'
import RepositoryCatalogSheet from '@/components/repositories/RepositoryCatalogSheet.vue'
import ImagesView from '@/views/ImagesView.vue'
import LoginView from '@/views/LoginView.vue'
import RepositoriesView from '@/views/RepositoriesView.vue'
import ScheduledScansView from '@/views/ScheduledScansView.vue'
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
      { path: '/vulnerabilities', name: 'vulnerabilities', component: { template: '<div />' } },
      { path: '/repositories', name: 'repositories', component: { template: '<div />' } },
      { path: '/scheduled-scans', name: 'scheduled-scans', component: { template: '<div />' } },
      { path: '/ai-chat', name: 'ai-chat', component: { template: '<div />' } },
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

  it('mounts LoginView and displays invalid credential alert after failed login', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/login?expired=1')
    await router.isReady()

    mockedApiFetch.mockRejectedValue(new ApiError(401, 'unauthorized'))

    const wrapper = mount(LoginView, {
      global: { plugins: [i18n, router] },
    })

    expect(wrapper.text()).toContain('Your session expired. Sign in again to continue.')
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
  })

  it('renders AppShell with four navigation areas', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/')
    await router.isReady()

    const wrapper = mount(AppShell, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('Dashboard')
    expect(wrapper.text()).toContain('Images')
    expect(wrapper.text()).toContain('Vulnerabilities')
    expect(wrapper.text()).toContain('Repositories')
    expect(wrapper.text()).toContain('Scheduled Scans')
    expect(wrapper.text()).toContain('AI Chat')
  })

  it('mounts ImagesView with populated rows', async () => {
    const i18n = createTestI18n('en')
    mockedApiFetch.mockResolvedValue([
      {
        id: 1,
        reference: 'ghcr.io/tidecheck/sample:1.0',
        digest: 'sha256:1234567890abcdef',
        sourceType: 'REGISTRY',
        architecture: 'amd64',
        sizeBytes: 5_242_880,
        status: 'ACTIVE',
        createdAt: '2026-11-18T10:00:00Z',
      },
    ])

    const wrapper = mount(ImagesView, { global: { plugins: [i18n] } })
    await flushPromises()

    expect(wrapper.text()).toContain('ghcr.io/tidecheck/sample:1.0')
    expect(wrapper.text()).toContain('5.0 MB')
  })

  it('mounts VulnerabilitiesView with search input and findings', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path.startsWith('/findings')) {
        return [
          {
            id: 5,
            scanJobId: 1,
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

    const wrapper = mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.find('search').exists()).toBe(true)
    expect(wrapper.text()).toContain('CVE-2026-1000')
    expect(wrapper.text()).toContain('openssl@3.0.1')
  })

  it('applies route query filters on initial VulnerabilitiesView mount', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities?severity=CRITICAL&status=OPEN')
    await router.isReady()

    mockedApiFetch.mockResolvedValue([])

    mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(mockedApiFetch).toHaveBeenCalledWith('/findings?severity=CRITICAL&status=OPEN', {
      signal: expect.any(AbortSignal),
    })
  })

  it('renders the Images tab with last scan status and failure reason', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities?tab=images')
    await router.isReady()

    const failedJob = {
      id: 42,
      imageId: 1,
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
        return [
          {
            imageId: 1,
            reference: 'ghcr.io/tidecheck/api:1.4.0',
            architecture: 'amd64',
            sourceType: 'REGISTRY',
            scanCount: 3,
            lastJob: failedJob,
          },
        ]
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
      id: 1,
      imageId: 1,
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
        return [
          {
            imageId: 1,
            reference: 'ghcr.io/acme/api:1.4.0',
            architecture: 'amd64',
            sourceType: 'REGISTRY',
            scanCount: 1,
            lastJob: baseJob,
          },
          {
            imageId: 2,
            reference: 'ghcr.io/acme/worker:2.0.1',
            architecture: 'arm64',
            sourceType: 'ARCHIVE',
            scanCount: 2,
            lastJob: { ...baseJob, id: 2, status: 'COMPLETED', errorMessage: null },
          },
          {
            imageId: 3,
            reference: 'alpine:3.20',
            architecture: 'amd64',
            sourceType: 'REGISTRY',
            scanCount: 0,
            lastJob: null,
          },
        ]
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
      id: 42,
      imageId: 1,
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
        return [
          {
            imageId: 1,
            reference: 'ghcr.io/tidecheck/api:1.4.0',
            architecture: 'amd64',
            sourceType: 'REGISTRY',
            scanCount: 1,
            lastJob: job,
          },
        ]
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

  it('mounts RepositoriesView and ScheduledScansView with API data', async () => {
    const i18n = createTestI18n('en')
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/repositories') {
        return [
          {
            id: 1,
            name: 'prod-ghcr',
            url: 'https://ghcr.io',
            repositoryType: 'GHCR',
            credentialFingerprint: 'abc123456789xyz',
            createdAt: '2026-11-18T10:00:00Z',
          },
        ]
      }
      if (path === '/repositories/types') {
        return ['GHCR', 'GENERIC']
      }
      if (path === '/schedules') {
        return [
          {
            id: 2,
            name: 'nightly',
            imageId: 1,
            cron: '0 3 * * *',
            scanners: ['trivy'],
            enabled: true,
            nextRunAt: '2026-11-19T03:00:00Z',
            lastRunAt: null,
          },
        ]
      }
      if (path === '/images') {
        return [
          {
            id: 1,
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

    const reposWrapper = mount(RepositoriesView, { global: { plugins: [i18n] } })
    const schedWrapper = mount(ScheduledScansView, { global: { plugins: [i18n] } })
    await flushPromises()

    expect(reposWrapper.text()).toContain('prod-ghcr')
    expect(reposWrapper.text()).toContain('GitHub Container Registry')
    expect(schedWrapper.text()).toContain('nightly')
    expect(schedWrapper.text()).toContain('alpine:3.20')
  })

  it('filters already-added images out of RepositoryCatalogSheet discovery', async () => {
    const i18n = createTestI18n('en')
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/images') {
        return [
          {
            id: 1,
            reference: 'ghcr.io/tidecheck/already-added:1.0',
            digest: null,
            sourceType: 'REGISTRY',
            architecture: 'amd64',
            sizeBytes: null,
            status: 'ACTIVE',
            createdAt: '2026-11-18T10:00:00Z',
          },
        ]
      }
      if (path === '/repositories/1/catalog') {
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

    mount(RepositoryCatalogSheet, {
      props: {
        open: true,
        repository: {
          id: 1,
          name: 'prod-ghcr',
          url: 'https://ghcr.io',
          repositoryType: 'GHCR',
          credentialFingerprint: 'abc',
          createdAt: '2026-11-18T10:00:00Z',
        },
      },
      global: { plugins: [i18n] },
    })
    await flushPromises()

    expect(document.body.textContent).not.toContain('ghcr.io/tidecheck/already-added:1.0')
    expect(document.body.textContent).toContain('ghcr.io/tidecheck/brand-new:2.0')
    expect(document.body.textContent).toContain('Select all (1)')
  })
})

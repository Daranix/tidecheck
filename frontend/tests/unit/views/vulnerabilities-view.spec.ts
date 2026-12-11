// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { makeRouter, mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import VulnerabilitiesView from '@/views/VulnerabilitiesView.vue'
import { useSettingsStore } from '@/stores/settings'

describe('VulnerabilitiesView', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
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
            sources: [],
            ignored: false,
            note: null,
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

  it('computes the severity summary and top components over the full filtered set', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path.startsWith('/findings/summary')) {
        return {
          totalItems: 21043,
          bySeverity: { CRITICAL: 318, HIGH: 4345, MEDIUM: 13120, LOW: 2596, UNKNOWN: 664 },
          topComponents: [
            { component: 'openssl', total: 9000, bySeverity: { HIGH: 9000 } },
            { component: 'curl', total: 5000, bySeverity: { CRITICAL: 5000 } },
          ],
        }
      }
      if (path.startsWith('/findings')) {
        return {
          items: [{
            id: '5',
            scanJobId: '1',
            scanner: 'trivy',
            vulnId: 'CVE-2026-1000',
            severity: 'LOW',
            component: 'zlib',
            version: '1.2.13',
            detail: 'Details',
            sources: [],
            ignored: false,
            note: null,
            createdAt: '2026-11-18T10:00:00Z',
          }],
          totalItems: 21043,
          totalPages: 211,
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

    // The visible page holds one finding, but the summary must describe all 21,043.
    expect(wrapper.text()).toContain('21,043')
    expect(wrapper.text()).toContain('4,345')
    expect(wrapper.text()).toContain('openssl')
    expect(wrapper.text()).toContain('curl')
  })

  it('refetches the summary when the filters change', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/vulnerabilities')
    await router.isReady()

    mockedApiFetch.mockResolvedValue([])

    mount(VulnerabilitiesView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    await router.push('/vulnerabilities?severity=HIGH')
    await flushPromises()

    expect(
      mockedApiFetch.mock.calls.some(([path]) =>
        typeof path === 'string'
        && path.startsWith('/findings/summary')
        && new URLSearchParams(path.split('?')[1]).get('severity') === 'HIGH',
      ),
    ).toBe(true)
  })

})

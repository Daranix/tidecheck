// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { makeRouter, mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import RegistriesView from '@/views/RegistriesView.vue'
import ScheduledScansView from '@/views/ScheduledScansView.vue'

describe('Registries and scheduled scans', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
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

})

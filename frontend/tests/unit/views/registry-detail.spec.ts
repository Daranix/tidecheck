// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { makeRouter, mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import RegistryDetailView from '@/views/RegistryDetailView.vue'

describe('RegistryDetailView', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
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

})

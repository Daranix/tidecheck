// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import RegistryCatalogSheet from '@/components/registries/RegistryCatalogSheet.vue'

describe('RegistryCatalogSheet', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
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

  it('marks a truncated catalog so the list is not read as complete', async () => {
    const i18n = createTestI18n('en')
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/images') {
        return { items: [], totalItems: 0, totalPages: 1, page: 1, size: 100 }
      }
      if (path === '/registries/1/catalog') {
        return {
          images: ['ghcr.io/tidecheck/a:1.0', 'ghcr.io/tidecheck/b:1.0'],
          message: 'Discovered 2 image(s)',
          truncated: true,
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

    expect(document.body.textContent).toContain('2+')
  })
})

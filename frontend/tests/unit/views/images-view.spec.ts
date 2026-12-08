// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { makeRouter, mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import ImagesView from '@/views/ImagesView.vue'

describe('ImagesView', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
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

})

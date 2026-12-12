// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { makeRouter, mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import ImageDetailView from '@/views/ImageDetailView.vue'

/** Summary of the whole image, far beyond the 500 rows one findings page can hold. */
function summaryPayload() {
  return {
    totalItems: 21_043,
    bySeverity: { CRITICAL: 318, HIGH: 4_345 },
    byScanner: {
      trivy: { CRITICAL: 318, HIGH: 3_000 },
      grype: { HIGH: 1_345 },
    },
    topComponents: [
      { component: 'openssl', total: 9_000, bySeverity: { CRITICAL: 318, HIGH: 8_682 } },
      { component: 'curl', total: 5_000, bySeverity: { HIGH: 5_000 } },
    ],
  }
}

function summaryCalls(): string[] {
  return mockedApiFetch.mock.calls
    .map(([path]) => String(path))
    .filter((path) => path.startsWith('/findings/summary'))
}

async function mountView(): Promise<Awaited<ReturnType<typeof mount>>> {
  const router = makeRouter()
  await router.push('/images/1')
  await router.isReady()
  const wrapper = mount(ImageDetailView, {
    global: { plugins: [createTestI18n('en'), router] },
  })
  await flushPromises()
  return wrapper
}

describe('ImageDetailView charts', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('draws the charts from the summary even when the findings page is empty', async () => {
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path.startsWith('/findings/summary')) return summaryPayload()
      if (path.startsWith('/findings')) {
        return { items: [], totalItems: 21_043, totalPages: 43, page: 1, size: 500 }
      }
      return []
    })

    const wrapper = await mountView()

    expect(wrapper.text()).toContain('21,043')
    expect(wrapper.text()).toContain('openssl')
    expect(wrapper.text()).toContain('curl')
    expect(wrapper.text()).toContain('trivy')
    expect(wrapper.text()).toContain('grype')
  })

  it('asks the summary only for the image and leaves the table on its own page request', async () => {
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path.startsWith('/findings/summary')) return summaryPayload()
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
          totalItems: 21_043,
          totalPages: 43,
          page: 1,
          size: 500,
        }
      }
      return []
    })

    const wrapper = await mountView()

    expect(summaryCalls()).toEqual(['/findings/summary?imageId=1&ignored=false'])
    expect(wrapper.text()).toContain('21,043')
    expect(wrapper.text()).toContain('4,663')
    const tableCall = mockedApiFetch.mock.calls
      .map(([path]) => String(path))
      .find((path) => path.startsWith('/findings?'))
    expect(tableCall).toContain('size=500')
  })
})

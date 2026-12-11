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

const IMAGE = {
  id: '1',
  reference: 'ghcr.io/tidecheck/sample:1.0',
  digest: 'sha256:1234567890abcdef',
  sourceType: 'REGISTRY',
  architecture: 'amd64',
  sizeBytes: 5_242_880,
  status: 'ACTIVE',
  createdAt: '2026-11-18T10:00:00Z',
}

function imagePage() {
  return {
    items: [IMAGE],
    totalItems: 1,
    totalPages: 1,
    page: 1,
    size: 100,
  }
}

function overviewPage(lastJob: Record<string, unknown> | null, openFindings = 0) {
  return {
    items: [
      {
        imageId: IMAGE.id,
        reference: IMAGE.reference,
        architecture: IMAGE.architecture,
        sourceType: IMAGE.sourceType,
        scanCount: lastJob ? 2 : 0,
        openFindings,
        criticalFindings: 0,
        highFindings: 0,
        lastJob,
      },
    ],
    totalItems: 1,
    totalPages: 1,
    page: 1,
    size: 100,
  }
}

function runningJob() {
  return {
    id: 'job-running',
    imageId: IMAGE.id,
    imageReference: IMAGE.reference,
    scheduleId: null,
    status: 'RUNNING',
    scanners: ['trivy'],
    triggeredBy: 'manual',
    errorMessage: null,
    createdAt: '2026-11-18T10:00:00Z',
    startedAt: '2026-11-18T10:00:01Z',
    finishedAt: null,
  }
}

async function mountView(): Promise<Awaited<ReturnType<typeof mount>>> {
  const router = makeRouter()
  await router.push('/images')
  await router.isReady()
  const wrapper = mount(ImagesView, {
    global: { plugins: [createTestI18n('en'), router] },
  })
  await flushPromises()
  return wrapper
}

describe('ImagesView', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('mounts ImagesView with populated rows', async () => {
    mockedApiFetch.mockResolvedValue(imagePage())

    const wrapper = await mountView()

    expect(wrapper.text()).toContain('ghcr.io/tidecheck/sample:1.0')
  })

  it('does not render a permanently empty Size column', async () => {
    mockedApiFetch.mockResolvedValue(imagePage())

    const wrapper = await mountView()

    expect(wrapper.text()).not.toContain('Size')
    expect(wrapper.text()).not.toContain('5.0 MB')
  })

  it('labels findings from the previous scan while a scan is running', async () => {
    mockedApiFetch.mockImplementation((path: string) =>
      Promise.resolve(
        path.startsWith('/scans/overview')
          ? overviewPage(runningJob(), 602)
          : imagePage(),
      ),
    )

    const wrapper = await mountView()

    expect(wrapper.text()).toContain('602')
    expect(wrapper.text()).toContain('previous scan')
  })

  it('does not label findings as stale once the scan finished', async () => {
    const completedJob = {
      ...runningJob(),
      status: 'COMPLETED',
      finishedAt: '2026-11-18T10:02:11Z',
    }
    mockedApiFetch.mockImplementation((path: string) =>
      Promise.resolve(path.startsWith('/scans/overview') ? overviewPage(completedJob, 602) : imagePage()),
    )

    const wrapper = await mountView()

    expect(wrapper.text()).toContain('602')
    expect(wrapper.text()).not.toContain('previous scan')
  })
})

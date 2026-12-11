// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import type { DashboardView as DashboardSummary, JobView } from '@/api/types'
import { createTestI18n } from '../support/i18n'
import DashboardView from '@/views/DashboardView.vue'

vi.mock('@/api/client', () => ({ apiFetch: vi.fn() }))

const mockedApiFetch = vi.mocked(apiFetch)

const job: JobView = {
  id: '1',
  imageId: '7',
  imageReference: 'registry.example.com/app:1.0',
  scheduleId: null,
  status: 'COMPLETED',
  scanners: ['trivy'],
  triggeredBy: 'manual',
  errorMessage: null,
  createdAt: '2026-11-18T10:00:00Z',
  startedAt: '2026-11-18T10:00:01Z',
  finishedAt: '2026-11-18T10:00:05Z',
}

const base: DashboardSummary = {
  activeImages: 0,
  openFindings: 0,
  currentFindings: 0,
  criticalOpenFindings: 0,
  scansLast24Hours: 0,
  findingsBySeverity: {},
  recentJobs: [],
  charts: {
    severity: { total: 0, slices: [] },
    scanStatus: { total: 0, successRate: 0, slices: [] },
    scannerActivity: [],
  },
}

const globalStubs = {
  RouterLink: {
    props: ['to'],
    template: '<a><slot /></a>',
  },
}

describe('DashboardView', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('renders empty states when no data is available', async () => {
    mockedApiFetch.mockResolvedValue(base)

    const wrapper = mount(DashboardView, {
      global: { plugins: [createTestI18n()], stubs: globalStubs },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('No findings yet. Run a scan to populate.')
    expect(wrapper.text()).toContain('No scans yet.')
  })

  it('renders populated KPIs, severity counts and recent scans', async () => {
    mockedApiFetch.mockResolvedValue({
      ...base,
      activeImages: 4,
      openFindings: 9,
      currentFindings: 5,
      criticalOpenFindings: 2,
      scansLast24Hours: 6,
      findingsBySeverity: { CRITICAL: 2, HIGH: 7 },
      recentJobs: [job],
      charts: {
        severity: {
          total: 9,
          slices: [
            { severity: 'CRITICAL', count: 2, percent: 29 },
            { severity: 'HIGH', count: 7, percent: 100 },
          ],
        },
        scanStatus: {
          total: 1,
          successRate: 100,
          slices: [{ status: 'COMPLETED', count: 1 }],
        },
        scannerActivity: [
          {
            scanner: 'trivy',
            total: 1,
            counts: { COMPLETED: 1 },
          },
        ],
      },
    })

    const wrapper = mount(DashboardView, {
      global: { plugins: [createTestI18n()], stubs: globalStubs },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('CRITICAL')
    expect(wrapper.text()).toContain('7')
    expect(wrapper.text()).toContain('Current findings')
    expect(wrapper.text()).toContain('5')
    expect(wrapper.text()).toContain('registry.example.com/app:1.0')
    expect(wrapper.text()).toContain('Completed')
    expect(wrapper.text()).toContain('100%')
    expect(wrapper.text()).toContain('Success rate (last 24h)')
    expect(wrapper.text()).toContain('Scanner usage (last 24h)')
    // The status slices stay a sample of the most recent jobs, so their note stays visible.
    expect(wrapper.text()).toContain('Recent jobs')
    expect(wrapper.text()).not.toContain('No scans yet.')
  })

  it('keeps severity bars max-relative while percent stays total-relative', async () => {
    mockedApiFetch.mockResolvedValue({
      ...base,
      findingsBySeverity: { CRITICAL: 2, HIGH: 7, MEDIUM: 1 },
      charts: {
        severity: {
          total: 10,
          slices: [
            { severity: 'CRITICAL', count: 2, percent: 20 },
            { severity: 'HIGH', count: 7, percent: 70 },
            { severity: 'MEDIUM', count: 1, percent: 10 },
          ],
        },
        scanStatus: { total: 0, successRate: 0, slices: [] },
        scannerActivity: [],
      },
    })

    const wrapper = mount(DashboardView, {
      global: { plugins: [createTestI18n()], stubs: globalStubs },
    })
    await flushPromises()

    const widths = wrapper
      .findAll('div[style]')
      .map((element) => element.attributes('style'))
      .filter((style) => style?.startsWith('width:'))

    expect(widths).toEqual(['width: 29%;', 'width: 100%;', 'width: 14%;'])
  })

  it('shows an API error instead of stale metrics', async () => {
    mockedApiFetch.mockRejectedValue(new Error('service unavailable'))

    const wrapper = mount(DashboardView, {
      global: { plugins: [createTestI18n()], stubs: globalStubs },
    })
    await flushPromises()

    expect(wrapper.find('[role="alert"]').text()).toContain('service unavailable')
  })

  it('refreshes metrics when the Refresh button is clicked', async () => {
    mockedApiFetch
      .mockResolvedValueOnce(base)
      .mockResolvedValueOnce({ ...base, activeImages: 5 })

    const wrapper = mount(DashboardView, {
      global: { plugins: [createTestI18n()], stubs: globalStubs },
    })
    await flushPromises()
    expect(wrapper.text()).toContain('0')

    await wrapper.get('button').trigger('click')
    await flushPromises()

    expect(mockedApiFetch).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('5')
  })
})

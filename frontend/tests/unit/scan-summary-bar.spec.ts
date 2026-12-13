// @vitest-environment jsdom
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { ImageScanOverviewView, JobStatus } from '@/api/types'
import ScanSummaryBar from '@/components/scans/ScanSummaryBar.vue'
import { createTestI18n } from '../support/i18n'

function makeItem(id: string, status: JobStatus | null, partial = false): ImageScanOverviewView {
  return {
    imageId: id,
    reference: `ghcr.io/acme/api:${id}`,
    architecture: 'amd64',
    sourceType: 'REGISTRY',
    scanCount: status === null ? 0 : 1,
    openFindings: 0,
    lastJob:
      status === null
        ? null
        : {
            id,
            imageId: id,
            imageReference: `ghcr.io/acme/api:${id}`,
            scheduleId: null,
            status,
            partial,
            scanners: ['trivy'],
            triggeredBy: 'scheduler',
            errorMessage: null,
            createdAt: '2026-11-18T10:00:00Z',
            startedAt: '2026-11-18T10:00:01Z',
            finishedAt: status === 'COMPLETED' || status === 'FAILED' ? '2026-11-18T10:02:11Z' : null,
          },
  }
}

describe('ScanSummaryBar', () => {
  it('renders running, partial and cancelled buckets so every chip adds up to the total', () => {
    // Until frontend/src/api/types.ts lists CANCELLED, the test widens the wire value.
    const cancelledStatus = 'CANCELLED' as unknown as JobStatus
    const items = [
      ...Array.from({ length: 8 }, (_, index) => makeItem(`ok-${index}`, 'COMPLETED')),
      makeItem('running-a', 'RUNNING'),
      makeItem('running-b', 'RUNNING'),
      makeItem('partial', 'COMPLETED', true),
      makeItem('queued', 'QUEUED'),
      makeItem('failed', 'FAILED'),
      makeItem('cancelled', cancelledStatus),
      makeItem('never', null),
    ]

    const wrapper = mount(ScanSummaryBar, {
      props: { items },
      global: { plugins: [createTestI18n('en')] },
    })

    const text = wrapper.text()
    expect(text).toContain('All images')
    expect(text).toContain('15')
    expect(text).toContain('Running')
    expect(text).toContain('Partial')
    expect(text).toContain('Cancelled')
    expect(text).toContain('Success')
    expect(text).toContain('Failing')
    expect(text).toContain('Never scanned')
  })
})

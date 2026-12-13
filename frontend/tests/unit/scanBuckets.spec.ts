import { describe, expect, it } from 'vitest'
import type { ImageScanOverviewView, JobStatus } from '@/api/types'
import {
  countScanBuckets,
  isInFlight,
  matchesScanBucket,
  scanBucketOf,
} from '@/components/scans/scanBuckets'

function makeItem(
  status: JobStatus | null,
  overrides: Partial<ImageScanOverviewView> = {},
  partial = false,
): ImageScanOverviewView {
  return {
    imageId: '1',
    reference: 'ghcr.io/acme/api:1.4.0',
    architecture: 'amd64',
    sourceType: 'REGISTRY',
    scanCount: status === null ? 0 : 1,
    openFindings: 0,
    lastJob:
      status === null
        ? null
        : {
            id: '1',
            imageId: '1',
            imageReference: 'ghcr.io/acme/api:1.4.0',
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
    ...overrides,
  }
}

describe('scanBuckets', () => {
  // Until frontend/src/api/types.ts lists CANCELLED, tests widen the wire value locally.
  const CANCELLED = 'CANCELLED' as unknown as JobStatus
  const never = makeItem(null)
  const running = makeItem('RUNNING')
  const queued = makeItem('QUEUED')
  const partial = makeItem('COMPLETED', {}, true)
  const failing = makeItem('FAILED')
  const healthy = makeItem('COMPLETED')
  const cancelled = makeItem(CANCELLED)

  it('assigns every image to exactly one bucket', () => {
    expect(scanBucketOf(never)).toBe('never')
    expect(scanBucketOf(running)).toBe('running')
    expect(scanBucketOf(queued)).toBe('running')
    expect(scanBucketOf(partial)).toBe('partial')
    expect(scanBucketOf(failing)).toBe('failing')
    expect(scanBucketOf(healthy)).toBe('success')
    expect(scanBucketOf(cancelled)).toBe('cancelled')
  })

  it('counts all buckets so they sum to the total', () => {
    const items = [never, running, queued, partial, failing, healthy, cancelled]
    const counts = countScanBuckets(items)

    expect(counts).toEqual({
      total: 7,
      success: 1,
      failing: 1,
      never: 1,
      running: 2,
      partial: 1,
      cancelled: 1,
    })
    expect(
      counts.success +
        counts.failing +
        counts.never +
        counts.running +
        counts.partial +
        counts.cancelled,
    ).toBe(counts.total)
    expect(countScanBuckets([])).toEqual({
      total: 0,
      success: 0,
      failing: 0,
      never: 0,
      running: 0,
      partial: 0,
      cancelled: 0,
    })
  })

  it('matches rows per bucket', () => {
    const items = [never, running, partial, failing, healthy]

    expect(items.filter((item) => matchesScanBucket(item, 'all'))).toHaveLength(5)
    expect(items.filter((item) => matchesScanBucket(item, 'running'))).toEqual([running])
    expect(items.filter((item) => matchesScanBucket(item, 'partial'))).toEqual([partial])
    expect(items.filter((item) => matchesScanBucket(item, 'failing'))).toEqual([failing])
    expect(items.filter((item) => matchesScanBucket(item, 'success'))).toEqual([healthy])
    expect(items.filter((item) => matchesScanBucket(item, 'never'))).toEqual([never])
  })

  it('treats queued and running jobs as in flight', () => {
    expect(isInFlight(running)).toBe(true)
    expect(isInFlight(queued)).toBe(true)
    expect(isInFlight(partial)).toBe(false)
    expect(isInFlight(healthy)).toBe(false)
    expect(isInFlight(never)).toBe(false)
    expect(isInFlight(cancelled)).toBe(false)
  })
})

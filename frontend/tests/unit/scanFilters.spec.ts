import { describe, expect, it } from 'vitest'
import type { ImageScanOverviewView } from '@/api/types'
import {
  countScanFilters,
  isFailing,
  isNeverScanned,
  matchesScanFilter,
} from '@/lib/scanFilters'

function makeItem(overrides: Partial<ImageScanOverviewView> = {}): ImageScanOverviewView {
  return {
    imageId: '1',
    reference: 'ghcr.io/acme/api:1.4.0',
    architecture: 'amd64',
    sourceType: 'REGISTRY',
    scanCount: 1,
    lastJob: {
      id: '1',
      imageId: '1',
      imageReference: 'ghcr.io/acme/api:1.4.0',
      scheduleId: null,
      status: 'COMPLETED',
      scanners: ['trivy'],
      triggeredBy: 'scheduler',
      errorMessage: null,
      createdAt: '2026-11-18T10:00:00Z',
      startedAt: '2026-11-18T10:00:01Z',
      finishedAt: '2026-11-18T10:02:11Z',
    },
    ...overrides,
  }
}

describe('scanFilters', () => {
  const failing = makeItem({ imageId: '2', lastJob: { ...makeItem().lastJob!, status: 'FAILED' } })
  const healthy = makeItem({ imageId: '3' })
  const never = makeItem({ imageId: '4', scanCount: 0, lastJob: null })
  const items = [failing, healthy, never]

  it('classifies failing and never scanned images', () => {
    expect(isFailing(failing)).toBe(true)
    expect(isFailing(healthy)).toBe(false)
    expect(isNeverScanned(never)).toBe(true)
    expect(isNeverScanned(healthy)).toBe(false)
  })

  it('counts buckets in one pass without double counting', () => {
    expect(countScanFilters(items)).toEqual({ total: 3, success: 1, failing: 1, never: 1 })
    expect(countScanFilters([])).toEqual({ total: 0, success: 0, failing: 0, never: 0 })
  })

  it('matches rows per filter', () => {
    expect(items.filter((item) => matchesScanFilter(item, 'all'))).toHaveLength(3)
    expect(items.filter((item) => matchesScanFilter(item, 'success'))).toEqual([healthy])
    expect(items.filter((item) => matchesScanFilter(item, 'failing'))).toEqual([failing])
    expect(items.filter((item) => matchesScanFilter(item, 'never'))).toEqual([never])
  })
})

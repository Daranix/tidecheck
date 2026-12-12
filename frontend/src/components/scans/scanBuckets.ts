import type { ImageScanOverviewView } from '@/api/types'
import {
  isFailing,
  isNeverScanned,
  type ScanFilter,
} from '@/lib/scanFilters'

/** Every bucket the overview summary can show: the filterable states plus in-flight ones. */
export type ScanBucket = ScanFilter | 'running' | 'partial'

export interface ScanBucketCounts {
  total: number
  success: number
  failing: number
  never: number
  running: number
  partial: number
}

/** True while a job is queued or running: its findings still belong to earlier scans. */
export function isInFlight(item: ImageScanOverviewView): boolean {
  return item.lastJob?.status === 'RUNNING' || item.lastJob?.status === 'QUEUED'
}

/** True when the latest job completed but at least one scanner failed. */
export function isPartial(item: ImageScanOverviewView): boolean {
  return item.lastJob?.status === 'COMPLETED' && item.lastJob.partial === true
}

/**
 * The single bucket an image belongs to. The order makes the buckets a partition:
 * every image is counted once, so the buckets always sum to the total.
 */
export function scanBucketOf(item: ImageScanOverviewView): Exclude<ScanBucket, 'all'> {
  if (isNeverScanned(item)) return 'never'
  if (isInFlight(item)) return 'running'
  if (isFailing(item)) return 'failing'
  if (isPartial(item)) return 'partial'
  return 'success'
}

/** Counts the images per bucket in a single pass. */
export function countScanBuckets(
  items: readonly ImageScanOverviewView[],
): ScanBucketCounts {
  const counts: ScanBucketCounts = {
    total: items.length,
    success: 0,
    failing: 0,
    never: 0,
    running: 0,
    partial: 0,
  }
  for (const item of items) {
    counts[scanBucketOf(item)] += 1
  }
  return counts
}

/** Applies the active overview bucket to an image row. */
export function matchesScanBucket(
  item: ImageScanOverviewView,
  bucket: ScanBucket,
): boolean {
  return bucket === 'all' || scanBucketOf(item) === bucket
}

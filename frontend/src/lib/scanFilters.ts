import type { ImageScanOverviewView } from '@/api/types'

/** Status buckets the operator can filter the overview table by. */
export type ScanFilter = 'all' | 'success' | 'failing' | 'never'

export interface ScanFilterCounts {
  total: number
  success: number
  failing: number
  never: number
}

/** True when the image's latest job completed successfully. */
export function isSuccess(item: ImageScanOverviewView): boolean {
  return item.lastJob?.status === 'COMPLETED'
}

/** True when the image's latest job failed, regardless of earlier successes. */
export function isFailing(item: ImageScanOverviewView): boolean {
  return item.lastJob?.status === 'FAILED'
}

/** True when the image has no scan history at all. */
export function isNeverScanned(item: ImageScanOverviewView): boolean {
  return item.lastJob === null
}

/** Counts the images per filter bucket in a single pass. */
export function countScanFilters(items: readonly ImageScanOverviewView[]): ScanFilterCounts {
  let success = 0
  let failing = 0
  let never = 0
  for (const item of items) {
    if (isNeverScanned(item)) never += 1
    else if (isFailing(item)) failing += 1
    else if (isSuccess(item)) success += 1
  }
  return { total: items.length, success, failing, never }
}

/** Applies the active overview filter to an image row. */
export function matchesScanFilter(item: ImageScanOverviewView, filter: ScanFilter): boolean {
  if (filter === 'success') return isSuccess(item)
  if (filter === 'failing') return isFailing(item)
  if (filter === 'never') return isNeverScanned(item)
  return true
}

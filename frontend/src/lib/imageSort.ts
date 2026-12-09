import type { FindingView, ImageScanOverviewView, ImageView, JobView, Severity } from '@/api/types'

export type ImageSort =
  | 'risk'
  | 'name'
  | 'lastScan'
  | 'source'
  | 'arch'
  | 'digest'
  | 'size'
  | 'created'
export type FindingSort =
  | 'vulnerability'
  | 'severity'
  | 'component'
  | 'scanner'
  | 'ignored'
  | 'created'
export type JobSort =
  | 'id'
  | 'image'
  | 'status'
  | 'scanners'
  | 'started'
  | 'duration'
  | 'trigger'
  | 'failureReason'
export type SortDirection = 'asc' | 'desc'

export interface ListQueryParams {
  sortBy?: string
  sortDir?: SortDirection
  page?: number
  size?: number
  registryId?: string
}

export function buildListQueryString(params?: ListQueryParams): string {
  if (!params) return ''
  const search = new URLSearchParams()
  if (params.sortBy) search.set('sortBy', params.sortBy)
  if (params.sortDir) search.set('sortDir', params.sortDir)
  if (params.page !== undefined && params.page > 0) search.set('page', String(params.page))
  if (params.size !== undefined && params.size > 0) search.set('size', String(params.size))
  if (params.registryId !== undefined && params.registryId !== '') {
    search.set('registryId', String(params.registryId))
  }
  const qs = search.toString()
  return qs ? `?${qs}` : ''
}

export function parseQuerySort<T extends string>(
  raw: unknown,
  allowed: readonly T[],
  fallback: T,
): T {
  return typeof raw === 'string' && (allowed as readonly string[]).includes(raw)
    ? (raw as T)
    : fallback
}

export function parseQueryDir(raw: unknown, fallback: SortDirection): SortDirection {
  return raw === 'asc' || raw === 'desc' ? raw : fallback
}

export function parseQueryPage(raw: unknown, fallback = 1): number {
  const num = typeof raw === 'string' ? Number(raw) : Number.NaN
  return Number.isInteger(num) && num >= 1 ? num : fallback
}

export function parseQuerySize(raw: unknown, fallback = 100): number {
  const num = typeof raw === 'string' ? Number(raw) : Number.NaN
  return Number.isInteger(num) && num > 0 ? num : fallback
}

const SEVERITY_RANK: Record<Severity, number> = {
  CRITICAL: 6,
  HIGH: 5,
  MEDIUM: 4,
  LOW: 3,
  INFO: 2,
  UNKNOWN: 1,
}

function riskScore(overview: ImageScanOverviewView | undefined): number {
  if (!overview) return 0
  return (
    (overview.criticalFindings ?? 0) * 100000
    + (overview.highFindings ?? 0) * 1000
    + (overview.openFindings ?? 0)
  )
}

function compareImageColumn(
  a: ImageView,
  b: ImageView,
  sortBy: ImageSort,
  ovA: ImageScanOverviewView | undefined,
  ovB: ImageScanOverviewView | undefined,
): number {
  switch (sortBy) {
    case 'risk':
      return riskScore(ovA) - riskScore(ovB)
    case 'lastScan': {
      const timeA = ovA?.lastJob?.startedAt ?? ovA?.lastJob?.createdAt ?? ''
      const timeB = ovB?.lastJob?.startedAt ?? ovB?.lastJob?.createdAt ?? ''
      return timeA.localeCompare(timeB)
    }
    case 'name':
      return a.reference.localeCompare(b.reference)
    case 'source':
      return a.sourceType.localeCompare(b.sourceType)
    case 'arch':
      return a.architecture.localeCompare(b.architecture)
    case 'digest':
      return (a.digest ?? '').localeCompare(b.digest ?? '')
    case 'size':
      return (a.sizeBytes ?? -1) - (b.sizeBytes ?? -1)
    case 'created':
      return a.createdAt.localeCompare(b.createdAt)
  }
}

export function sortImages(
  items: readonly ImageView[],
  overviewByImageId: ReadonlyMap<string, ImageScanOverviewView>,
  sortBy: ImageSort,
  direction: SortDirection = 'desc',
): ImageView[] {
  const dir = direction === 'asc' ? 1 : -1
  return [...items].sort((a, b) => {
    const diff = compareImageColumn(
      a,
      b,
      sortBy,
      overviewByImageId.get(a.id),
      overviewByImageId.get(b.id),
    )
    if (diff !== 0) return diff * dir
    return a.reference.localeCompare(b.reference) || a.id.localeCompare(b.id)
  })
}

function compareFindingColumn(a: FindingView, b: FindingView, sortBy: FindingSort): number {
  switch (sortBy) {
    case 'severity':
      return (SEVERITY_RANK[a.severity] ?? 0) - (SEVERITY_RANK[b.severity] ?? 0)
    case 'vulnerability':
      return a.vulnId.localeCompare(b.vulnId)
    case 'component':
      return a.component.localeCompare(b.component) || (a.version ?? '').localeCompare(b.version ?? '')
    case 'scanner':
      return a.scanner.localeCompare(b.scanner)
    case 'ignored':
      return Number(a.ignored) - Number(b.ignored)
    case 'created':
      return a.createdAt.localeCompare(b.createdAt)
  }
}

export function sortFindings(
  items: readonly FindingView[],
  sortBy: FindingSort,
  direction: SortDirection = 'desc',
): FindingView[] {
  const dir = direction === 'asc' ? 1 : -1
  return [...items].sort((a, b) => {
    const diff = compareFindingColumn(a, b, sortBy)
    if (diff !== 0) return diff * dir
    const rankDiff = (SEVERITY_RANK[b.severity] ?? 0) - (SEVERITY_RANK[a.severity] ?? 0)
    if (rankDiff !== 0) return rankDiff
    return a.vulnId.localeCompare(b.vulnId) || a.id.localeCompare(b.id)
  })
}

function jobDurationMs(job: JobView): number {
  if (!job.finishedAt) return -1
  const start = Date.parse(job.startedAt ?? job.createdAt)
  const end = Date.parse(job.finishedAt)
  return Number.isFinite(start) && Number.isFinite(end) ? end - start : -1
}

function compareJobColumn(a: JobView, b: JobView, sortBy: JobSort): number {
  switch (sortBy) {
    case 'id':
      return a.id.localeCompare(b.id)
    case 'image':
      return (a.imageReference ?? `#${a.imageId}`).localeCompare(b.imageReference ?? `#${b.imageId}`)
    case 'status':
      return a.status.localeCompare(b.status)
    case 'scanners':
      return a.scanners.join(',').localeCompare(b.scanners.join(','))
    case 'started':
      return (a.startedAt ?? a.createdAt).localeCompare(b.startedAt ?? b.createdAt)
    case 'duration':
      return jobDurationMs(a) - jobDurationMs(b)
    case 'trigger':
      return a.triggeredBy.localeCompare(b.triggeredBy)
    case 'failureReason':
      return (a.errorMessage ?? '').localeCompare(b.errorMessage ?? '')
  }
}

export function sortJobs(
  items: readonly JobView[],
  sortBy: JobSort,
  direction: SortDirection = 'desc',
): JobView[] {
  const dir = direction === 'asc' ? 1 : -1
  return [...items].sort((a, b) => {
    const diff = compareJobColumn(a, b, sortBy)
    if (diff !== 0) return diff * dir
    return b.id.localeCompare(a.id)
  })
}

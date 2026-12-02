import type { CodeAnalysisInventory, Severity } from '@/api/types'

/** Display order for severity breakdowns: most urgent first. */
export const SEVERITY_ORDER: readonly Severity[] = [
  'CRITICAL',
  'HIGH',
  'MEDIUM',
  'LOW',
  'INFO',
  'UNKNOWN',
]

export interface SeveritySlice {
  severity: Severity
  count: number
}

export function findingTotal(counts: Partial<Record<Severity, number>> | null | undefined): number {
  if (!counts) return 0
  return Object.values(counts).reduce<number>((total, count) => total + (count ?? 0), 0)
}

/** Non-zero severities in urgency order, so a badge row never shows an empty count. */
export function severityBreakdown(
  counts: Partial<Record<Severity, number>> | null | undefined,
): SeveritySlice[] {
  if (!counts) return []
  return SEVERITY_ORDER.map((severity) => ({ severity, count: counts[severity] ?? 0 })).filter(
    (slice) => slice.count > 0,
  )
}

/** Percentage of the analysed lines that a language represents, clamped to 0–100. */
export function languageShare(lines: number, total: number): number {
  if (!Number.isFinite(lines) || !Number.isFinite(total) || total <= 0) return 0
  return Math.min(100, Math.max(0, Math.round((lines / total) * 1000) / 10))
}

/** Badge classes matching the severity design tokens. */
const SEVERITY_CLASSES: Record<Severity, string> = {
  CRITICAL: 'border-severity-critical/30 bg-severity-critical-bg text-severity-critical',
  HIGH: 'border-severity-high/30 bg-severity-high-bg text-severity-high',
  MEDIUM: 'border-severity-medium/30 bg-severity-medium-bg text-severity-medium',
  LOW: 'border-severity-low/30 bg-severity-low-bg text-severity-low',
  INFO: 'border-severity-info/30 bg-severity-info-bg text-severity-info',
  UNKNOWN: 'border-border bg-muted text-muted-foreground',
}

export function severityBadgeClass(severity: Severity): string {
  return SEVERITY_CLASSES[severity] ?? SEVERITY_CLASSES.UNKNOWN
}

export function formatCount(value: number): string {
  return new Intl.NumberFormat(undefined, { maximumFractionDigits: 0 }).format(value)
}

/** Compact duration between two instants; {@code null} when the run has not finished. */
export function formatDuration(startedAt: string | null, finishedAt: string | null): string | null {
  if (!startedAt || !finishedAt) return null
  const start = Date.parse(startedAt)
  const end = Date.parse(finishedAt)
  if (!Number.isFinite(start) || !Number.isFinite(end) || end < start) return null
  const seconds = Math.round((end - start) / 1000)
  if (seconds < 60) return `${seconds}s`
  const minutes = Math.floor(seconds / 60)
  if (minutes < 60) return `${minutes}m ${seconds % 60}s`
  const hours = Math.floor(minutes / 60)
  return `${hours}h ${minutes % 60}m`
}

/** Guard for an inventory whose files were truncated by the backend cap. */
export function isTruncated(inventory: CodeAnalysisInventory | null | undefined): boolean {
  return Boolean(inventory?.truncated)
}

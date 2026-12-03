import type { CodeAnalysisInventory, CodeAnalysisLanguageInsight, Severity } from '@/api/types'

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

/** Stable palette so a language keeps the same colour between repositories and runs. */
export const LANGUAGE_PALETTE: readonly string[] = [
  '#5b8def',
  '#2fb37c',
  '#e0932f',
  '#d95c5c',
  '#9b7bd4',
  '#2aa8a8',
  '#c45fa0',
  '#7a9c2f',
  '#4f9ad4',
  '#b06a3b',
]

export interface LanguageSegment {
  language: string
  files: number
  lines: number
  share: number
  color: string
}

function languageColor(language: string): string {
  let hash = 0
  for (let index = 0; index < language.length; index += 1) {
    hash = (hash * 31 + language.charCodeAt(index)) >>> 0
  }
  return LANGUAGE_PALETTE[hash % LANGUAGE_PALETTE.length]!
}

/** Largest language first, so the bar leads with what the code mostly is. */
export function languageSegments(
  languages: readonly CodeAnalysisLanguageInsight[],
  totalLines: number,
): LanguageSegment[] {
  return languages
    .filter((language) => language.lines > 0 || language.files > 0)
    .map((language) => ({
      language: language.language,
      files: language.files,
      lines: language.lines,
      share: languageShare(language.lines, totalLines),
      color: languageColor(language.language),
    }))
    .sort(
      (left, right) => right.lines - left.lines || left.language.localeCompare(right.language),
    )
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

/** Line marking for a finding: severity-tinted background with a matching inline-start rule. */
const SEVERITY_MARK_CLASSES: Record<Severity, string> = {
  CRITICAL: 'border-s-severity-critical bg-severity-critical-bg',
  HIGH: 'border-s-severity-high bg-severity-high-bg',
  MEDIUM: 'border-s-severity-medium bg-severity-medium-bg',
  LOW: 'border-s-severity-low bg-severity-low-bg',
  INFO: 'border-s-severity-info bg-severity-info-bg',
  UNKNOWN: 'border-s-border bg-muted',
}

export function severityMarkClass(severity: Severity): string {
  return SEVERITY_MARK_CLASSES[severity] ?? SEVERITY_MARK_CLASSES.UNKNOWN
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

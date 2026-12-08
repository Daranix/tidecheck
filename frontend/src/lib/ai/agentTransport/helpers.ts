import type { FindingView, ImageView, ScheduleView } from '@/api/types'
import { SUPPORTED_SCANNERS, type ScannerName } from '@/schemas/constants'
import type { AiTokenUsage } from '../types'
import type { ScanFindingsSummary } from './types'

export function buildSystemPrompt(images: ImageView[], schedules: ScheduleView[]): string {
  const imageSummary =
    images.length > 0
      ? images.map((img) => `#${img.id} ${img.reference} (${img.architecture})`).join(', ')
      : 'None registered yet'
  const scheduleSummary =
    schedules.length > 0
      ? schedules
          .map(
            (s) =>
              `#${s.id} "${s.name}" ${s.imageId === null ? 'imageId=ALL' : `imageId=${s.imageId}`} cron="${s.cron}" enabled=${String(s.enabled)}`,
          )
          .join(', ')
      : 'None configured yet'

  return [
    'You are the TIDECHECK Container Security Assistant connected to the TIDECHECK MCP server.',
    'Help operators scan container images, inspect findings, triage vulnerabilities, and manage recurring UTC cron scan schedules using natural language.',
    'Supported vulnerability scanners: trivy, grype, syft, dockle. Default to ["trivy", "grype"] when the user does not specify scanners.',
    'When the user references a container image tag not yet tracked, call registerImage first, then call triggerImageScan or createScanSchedule.',
    'triggerImageScan waits for scan completion by default (waitForCompletion=true) and returns the final job statuses, scanner logs, and findingsSummary.',
    'NEVER end your reply saying "give me a few seconds" or promising to send findings later when a job is still QUEUED or RUNNING: if completed=false or timedOut=true, call waitForScan({ jobId }) until completed=true, then summarize the actual findingsSummary or error.',
    'Use searchFindings and triageFinding when operators ask about CVEs or want to change finding statuses.',
    'Always convert natural-language scheduling cadences (e.g. "daily at 03:00", "every 6 hours", "every Monday at 02:00") into valid 5-field UNIX UTC cron expressions.',
    `Tracked images: ${imageSummary}.`,
    `Existing schedules: ${scheduleSummary}.`,
  ].join('\n')
}

export function extractUsageNumbers(usage: unknown): Partial<AiTokenUsage> {
  if (!usage || typeof usage !== 'object') return {}
  const u = usage as Record<string, unknown>
  const readCount = (val: unknown): number => {
    if (typeof val === 'number' && Number.isFinite(val)) return val
    if (val && typeof val === 'object' && 'total' in val) {
      const total = (val as { total?: unknown }).total
      return typeof total === 'number' && Number.isFinite(total) ? total : 0
    }
    return 0
  }
  const inputTokens = readCount(u.inputTokens)
  const outputTokens = readCount(u.outputTokens)
  const reasoningTokens =
    readCount(u.reasoningTokens)
    || (u.outputTokens && typeof u.outputTokens === 'object' && 'reasoning' in u.outputTokens
      ? Number((u.outputTokens as { reasoning?: unknown }).reasoning ?? 0)
      : 0)
  const totalTokens = readCount(u.totalTokens) || inputTokens + outputTokens
  return { inputTokens, outputTokens, reasoningTokens, totalTokens }
}

export function normalizeScanners(input?: string[]): ScannerName[] {
  const valid = (input ?? []).filter((s): s is ScannerName =>
    (SUPPORTED_SCANNERS as readonly string[]).includes(s.toLowerCase()),
  )
  return valid.length > 0 ? valid : ['trivy', 'grype']
}

export function isFinishedStatus(status: string | undefined): boolean {
  return status === 'COMPLETED' || status === 'FAILED'
}

export function buildFindingsSummary(findings: FindingView[]): ScanFindingsSummary {
  const bySeverity: Record<string, number> = {}
  const order = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']
  for (const item of findings) {
    bySeverity[item.severity] = (bySeverity[item.severity] ?? 0) + 1
  }
  const sorted = [...findings].sort((a, b) => {
    const rankDiff = order.indexOf(a.severity) - order.indexOf(b.severity)
    return rankDiff !== 0 ? rankDiff : b.id.localeCompare(a.id)
  })
  return {
    total: findings.length,
    bySeverity,
    topFindings: sorted.slice(0, 25),
  }
}

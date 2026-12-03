import type { CodeAnalysisFindingView, Severity } from '@/api/types'
import { SEVERITY_ORDER } from '@/lib/analysisInsights'

export interface FindingFileGroup {
  filePath: string
  findings: CodeAnalysisFindingView[]
  severityCounts: Partial<Record<Severity, number>>
}

function severityRank(severity: Severity): number {
  const index = SEVERITY_ORDER.indexOf(severity)
  return index === -1 ? SEVERITY_ORDER.length : index
}

function topSeverity(findings: readonly CodeAnalysisFindingView[]): number {
  return findings.reduce(
    (rank, finding) => Math.min(rank, severityRank(finding.severity)),
    SEVERITY_ORDER.length,
  )
}

/**
 * Groups findings by file. Files with the most urgent finding come first, then by path, so the
 * page still reads as a work queue while every file keeps its findings together.
 */
export function groupFindingsByFile(
  findings: readonly CodeAnalysisFindingView[],
): FindingFileGroup[] {
  const groups = new Map<string, CodeAnalysisFindingView[]>()
  for (const finding of findings) {
    const bucket = groups.get(finding.filePath)
    if (bucket) bucket.push(finding)
    else groups.set(finding.filePath, [finding])
  }

  return [...groups.entries()]
    .map(([filePath, fileFindings]) => {
      const ordered = [...fileFindings].sort(
        (left, right) =>
          left.startLine - right.startLine
          || left.endLine - right.endLine
          || left.ruleId.localeCompare(right.ruleId),
      )
      const severityCounts: Partial<Record<Severity, number>> = {}
      for (const finding of ordered) {
        severityCounts[finding.severity] = (severityCounts[finding.severity] ?? 0) + 1
      }
      return { filePath, findings: ordered, severityCounts }
    })
    .sort(
      (left, right) =>
        topSeverity(left.findings) - topSeverity(right.findings)
        || left.filePath.localeCompare(right.filePath),
    )
}

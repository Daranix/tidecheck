import type { CodeAnalysisFindingView, Severity } from '@/api/types'
import { SEVERITY_ORDER } from '@/lib/analysisInsights'

export interface MarkedLine {
  severity: Severity
  findings: CodeAnalysisFindingView[]
}

function severityRank(severity: Severity): number {
  const index = SEVERITY_ORDER.indexOf(severity)
  return index === -1 ? SEVERITY_ORDER.length : index
}

/**
 * Maps every line covered by a finding to its worst severity and the findings touching it, so a
 * whole-file view can tint the marked lines and explain them on hover. Lines are 1-based, and
 * ranges are clamped to the lines the view actually renders.
 */
export function markFindingLines(
  findings: readonly CodeAnalysisFindingView[],
  lineCount: number,
): Map<number, MarkedLine> {
  const marks = new Map<number, MarkedLine>()
  const limit = Math.max(0, Math.floor(lineCount))
  if (limit === 0) return marks

  for (const finding of findings) {
    const start = Math.max(1, finding.startLine)
    const end = Math.min(finding.endLine, limit)
    for (let line = start; line <= end; line += 1) {
      const mark = marks.get(line)
      if (!mark) {
        marks.set(line, { severity: finding.severity, findings: [finding] })
        continue
      }
      mark.findings.push(finding)
      if (severityRank(finding.severity) < severityRank(mark.severity)) {
        mark.severity = finding.severity
      }
    }
  }

  return marks
}

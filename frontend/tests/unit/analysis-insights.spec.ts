import { describe, expect, it } from 'vitest'
import {
  findingTotal,
  formatCount,
  formatDuration,
  isTruncated,
  languageSegments,
  languageShare,
  severityBreakdown,
  severityMarkClass,
} from '@/lib/analysisInsights'

describe('analysis insights helpers', () => {
  it('totals findings and ignores empty severities', () => {
    expect(findingTotal({ CRITICAL: 2, HIGH: 3, LOW: 0 })).toBe(5)
    expect(findingTotal(null)).toBe(0)
    expect(findingTotal({})).toBe(0)
  })

  it('orders the severity breakdown by urgency and drops zero counts', () => {
    expect(severityBreakdown({ LOW: 4, CRITICAL: 1, HIGH: 0, UNKNOWN: 2 })).toEqual([
      { severity: 'CRITICAL', count: 1 },
      { severity: 'LOW', count: 4 },
      { severity: 'UNKNOWN', count: 2 },
    ])
  })

  it('computes the language share with one decimal and clamps the range', () => {
    expect(languageShare(250, 1000)).toBe(25)
    expect(languageShare(1, 3)).toBe(33.3)
    expect(languageShare(0, 0)).toBe(0)
    expect(languageShare(5, 0)).toBe(0)
    expect(languageShare(-5, 10)).toBe(0)
  })

  it('segments the language bar by size and keeps colours stable per language', () => {
    const segments = languageSegments(
      [
        { language: 'CSS', files: 2, lines: 100 },
        { language: 'TypeScript', files: 10, lines: 900 },
      ],
      1000,
    )

    expect(segments.map((segment) => segment.language)).toEqual(['TypeScript', 'CSS'])
    expect(segments.map((segment) => segment.share)).toEqual([90, 10])
    expect(languageSegments([{ language: 'CSS', files: 1, lines: 1 }], 1)[0]!.color).toBe(
      segments[1]!.color,
    )
  })

  it('tints finding lines with the severity token', () => {
    expect(severityMarkClass('HIGH')).toContain('bg-severity-high-bg')
    expect(severityMarkClass('UNKNOWN')).toContain('bg-muted')
  })

  it('formats durations and rejects incomplete timestamps', () => {
    expect(formatDuration('2026-01-01T00:00:00Z', '2026-01-01T00:00:42Z')).toBe('42s')
    expect(formatDuration('2026-01-01T00:00:00Z', '2026-01-01T00:02:05Z')).toBe('2m 5s')
    expect(formatDuration('2026-01-01T00:00:00Z', '2026-01-01T01:10:00Z')).toBe('1h 10m')
    expect(formatDuration('2026-01-01T00:00:00Z', null)).toBeNull()
    expect(formatDuration(null, null)).toBeNull()
    expect(formatDuration('2026-01-01T00:00:10Z', '2026-01-01T00:00:00Z')).toBeNull()
  })

  it('reports truncation and formats counts', () => {
    expect(isTruncated({ fileCount: 5000, lineCount: 1, truncated: true, languages: [], files: [] })).toBe(
      true,
    )
    expect(isTruncated(null)).toBe(false)
    expect(formatCount(12345)).toBe((12345).toLocaleString())
  })
})

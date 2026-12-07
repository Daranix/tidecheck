import { describe, expect, it } from 'vitest'
import type { CodeAnalysisFindingView, Severity } from '@/api/types'
import { groupFindingsByFile } from '@/lib/findingGroups'

function finding(
  id: string,
  filePath: string,
  severity: Severity,
  startLine: number,
): CodeAnalysisFindingView {
  return {
    id,
    ruleId: `rule.${id}`,
    severity,
    filePath,
    startLine,
    endLine: startLine,
    message: `Message ${id}`,
    codeSnippet: null,
  }
}

describe('groupFindingsByFile', () => {
  it('groups by file, orders findings by line and counts severities', () => {
    const groups = groupFindingsByFile([
      finding('1', 'src/b.ts', 'HIGH', 40),
      finding('2', 'src/a.ts', 'MEDIUM', 9),
      finding('3', 'src/b.ts', 'HIGH', 4),
      finding('4', 'src/b.ts', 'LOW', 20),
    ])

    expect(groups.map((group) => group.filePath)).toEqual(['src/b.ts', 'src/a.ts'])
    expect(groups[0]!.findings.map((item) => item.id)).toEqual(['3', '4', '1'])
    expect(groups[0]!.severityCounts).toEqual({ HIGH: 2, LOW: 1 })
    expect(groups[1]!.severityCounts).toEqual({ MEDIUM: 1 })
  })

  it('puts the file with the most urgent finding first regardless of path', () => {
    const groups = groupFindingsByFile([
      finding('1', 'a.ts', 'LOW', 1),
      finding('2', 'z.ts', 'CRITICAL', 2),
    ])

    expect(groups.map((group) => group.filePath)).toEqual(['z.ts', 'a.ts'])
  })

  it('returns no group for no findings', () => {
    expect(groupFindingsByFile([])).toEqual([])
  })
})

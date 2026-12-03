import { describe, expect, it } from 'vitest'
import type { FindingFileGroup } from '@/lib/findingGroups'
import { buildScanFileTree, type ScanFileNodeDirectory } from '@/lib/scanFileTree'

function group(
  filePath: string,
  counts: FindingFileGroup['severityCounts'] = { HIGH: 1 },
): FindingFileGroup {
  return { filePath, findings: [], severityCounts: counts }
}

describe('buildScanFileTree', () => {
  it('nests affected files and counts findings per directory', () => {
    const tree = buildScanFileTree([
      group('src/server.ts', { HIGH: 2, LOW: 1 }),
      group('src/lib/util.ts', { LOW: 1 }),
      group('README.md', { INFO: 1 }),
    ])

    expect(tree.map((node) => node.name)).toEqual(['src', 'README.md'])
    const src = tree.find(
      (node) => node.type === 'directory' && node.name === 'src',
    ) as ScanFileNodeDirectory
    expect(src.findingCount).toBe(4)
    expect(src.children.map((node) => node.name)).toEqual(['lib', 'server.ts'])
  })

  it('keeps only files that were handed in, so files without findings never appear', () => {
    const tree = buildScanFileTree([group('src/server.ts')])

    const src = tree[0] as ScanFileNodeDirectory
    expect(src.children).toHaveLength(1)
    expect(src.children[0]!.path).toBe('src/server.ts')
    expect(src.children[0]!.type).toBe('file')
  })

  it('sorts numerically so file2 comes before file10', () => {
    const tree = buildScanFileTree([group('docs/file10.md'), group('docs/file2.md')])
    const docs = tree[0] as ScanFileNodeDirectory

    expect(docs.children.map((node) => node.name)).toEqual(['file2.md', 'file10.md'])
  })
})

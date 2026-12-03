import { describe, expect, it } from 'vitest'
import type { CodeAnalysisFileInsight } from '@/api/types'
import { buildFileTree, type FileTreeDirectory } from '@/lib/fileTree'

function file(path: string, lines = 10, findings: CodeAnalysisFileInsight['findingCounts'] = {}): CodeAnalysisFileInsight {
  return { path, language: 'TypeScript', lines, findingCounts: findings }
}

describe('buildFileTree', () => {
  it('nests paths, sorts directories before files and aggregates totals', () => {
    const tree = buildFileTree([
      file('src/server.ts', 10, { HIGH: 1 }),
      file('src/lib/util.ts', 5, { LOW: 2 }),
      file('README.md', 3),
    ])

    expect(tree.map((node) => node.name)).toEqual(['src', 'README.md'])
    const src = tree.find((node) => node.type === 'directory' && node.name === 'src') as FileTreeDirectory
    expect(src.fileCount).toBe(2)
    expect(src.lineCount).toBe(15)
    expect(src.findingCounts).toEqual({ HIGH: 1, LOW: 2 })
    expect(src.children.map((node) => node.name)).toEqual(['lib', 'server.ts'])
  })

  it('sorts numerically so file2 comes before file10', () => {
    const tree = buildFileTree([file('docs/file10.md'), file('docs/file2.md')])
    const docs = tree[0] as FileTreeDirectory

    expect(docs.children.map((node) => node.name)).toEqual(['file2.md', 'file10.md'])
  })

  it('only contains the files handed in, so a filter prunes the tree', () => {
    const tree = buildFileTree([file('src/lib/util.ts')])

    expect(tree).toHaveLength(1)
    const src = tree[0] as FileTreeDirectory
    expect(src.children).toHaveLength(1)
    expect(src.children[0]!.path).toBe('src/lib')
  })
})

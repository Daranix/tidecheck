import type { Severity } from '@/api/types'
import type { FindingFileGroup } from '@/lib/findingGroups'

export interface ScanFileNodeFile {
  type: 'file'
  name: string
  path: string
  severityCounts: Partial<Record<Severity, number>>
  findingCount: number
}

export interface ScanFileNodeDirectory {
  type: 'directory'
  name: string
  path: string
  children: ScanFileNode[]
  findingCount: number
}

export type ScanFileNode = ScanFileNodeFile | ScanFileNodeDirectory

/** Directories before files, then natural order, so `file2` sorts before `file10`. */
function compareNodes(left: ScanFileNode, right: ScanFileNode): number {
  if (left.type !== right.type) return left.type === 'directory' ? -1 : 1
  return left.name.localeCompare(right.name, undefined, { numeric: true, sensitivity: 'base' })
}

function finalize(node: ScanFileNodeDirectory): void {
  let findingCount = 0
  for (const child of node.children) {
    if (child.type === 'file') {
      findingCount += child.findingCount
      continue
    }
    finalize(child)
    findingCount += child.findingCount
  }
  node.findingCount = findingCount
  node.children.sort(compareNodes)
}

/**
 * Nests the scan's affected files into directories. Only files with findings are part of the tree,
 * because those are the only ones whose source is stored for the run.
 */
export function buildScanFileTree(groups: readonly FindingFileGroup[]): ScanFileNode[] {
  const root: ScanFileNodeDirectory = {
    type: 'directory',
    name: '',
    path: '',
    children: [],
    findingCount: 0,
  }
  const directories = new Map<string, ScanFileNodeDirectory>([['', root]])

  for (const group of groups) {
    const segments = group.filePath.split('/').filter(Boolean)
    if (segments.length === 0) continue

    let parent = root
    let prefix = ''
    for (const segment of segments.slice(0, -1)) {
      prefix = prefix ? `${prefix}/${segment}` : segment
      let directory = directories.get(prefix)
      if (!directory) {
        directory = {
          type: 'directory',
          name: segment,
          path: prefix,
          children: [],
          findingCount: 0,
        }
        directories.set(prefix, directory)
        parent.children.push(directory)
      }
      parent = directory
    }

    const findingCount = Object.values(group.severityCounts).reduce(
      (sum, count) => sum + (count ?? 0),
      0,
    )
    parent.children.push({
      type: 'file',
      name: segments[segments.length - 1]!,
      path: group.filePath,
      severityCounts: group.severityCounts,
      findingCount,
    })
  }

  finalize(root)
  return root.children
}

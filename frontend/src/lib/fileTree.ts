import type { CodeAnalysisFileInsight, Severity } from '@/api/types'

export interface FileTreeFile {
  type: 'file'
  name: string
  path: string
  file: CodeAnalysisFileInsight
}

export interface FileTreeDirectory {
  type: 'directory'
  name: string
  path: string
  children: FileTreeNode[]
  fileCount: number
  lineCount: number
  findingCounts: Partial<Record<Severity, number>>
}

export type FileTreeNode = FileTreeFile | FileTreeDirectory

/** Directories before files, then natural order, so `file2` sorts before `file10`. */
function compareNodes(left: FileTreeNode, right: FileTreeNode): number {
  if (left.type !== right.type) return left.type === 'directory' ? -1 : 1
  return left.name.localeCompare(right.name, undefined, { numeric: true, sensitivity: 'base' })
}

function mergeCounts(
  target: Partial<Record<Severity, number>>,
  source: Partial<Record<Severity, number>>,
): void {
  for (const [severity, count] of Object.entries(source) as [Severity, number][]) {
    if (!count) continue
    target[severity] = (target[severity] ?? 0) + count
  }
}

function finalize(node: FileTreeDirectory): void {
  let fileCount = 0
  let lineCount = 0
  const findingCounts: Partial<Record<Severity, number>> = {}
  for (const child of node.children) {
    if (child.type === 'file') {
      fileCount += 1
      lineCount += child.file.lines
      mergeCounts(findingCounts, child.file.findingCounts)
      continue
    }
    finalize(child)
    fileCount += child.fileCount
    lineCount += child.lineCount
    mergeCounts(findingCounts, child.findingCounts)
  }
  node.fileCount = fileCount
  node.lineCount = lineCount
  node.findingCounts = findingCounts
  node.children.sort(compareNodes)
}

/**
 * Nests a flat inventory into directories, aggregating file, line and severity totals on every
 * directory so a collapsed folder still communicates what it holds. Filtering happens before this
 * call, so the tree only contains the files that passed the filter.
 */
export function buildFileTree(files: readonly CodeAnalysisFileInsight[]): FileTreeNode[] {
  const root: FileTreeDirectory = {
    type: 'directory',
    name: '',
    path: '',
    children: [],
    fileCount: 0,
    lineCount: 0,
    findingCounts: {},
  }
  const directories = new Map<string, FileTreeDirectory>([['', root]])

  for (const file of files) {
    const segments = file.path.split('/').filter(Boolean)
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
          fileCount: 0,
          lineCount: 0,
          findingCounts: {},
        }
        directories.set(prefix, directory)
        parent.children.push(directory)
      }
      parent = directory
    }

    parent.children.push({
      type: 'file',
      name: segments[segments.length - 1]!,
      path: file.path,
      file,
    })
  }

  finalize(root)
  return root.children
}

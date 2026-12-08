import type { UIMessageStreamWriter } from 'ai'
import type { ImageView, JobView, ScanLogsView } from '@/api/types'
import type {
  AiFileTreeNode,
  AiInlineCitationItem,
  AiQueueEntry,
  AiTerminalEntry,
  AiTestResultSuite,
  TidecheckUIMessage,
} from '../types'

export interface ArtifactContext {
  getImages: () => ImageView[]
  writer: UIMessageStreamWriter<TidecheckUIMessage>
  queueItems: AiQueueEntry[]
  citations: AiInlineCitationItem[]
  fileNodes: AiFileTreeNode[]
  emitProgress: () => void
}

/** Projects scan jobs and their logs into the chat artifacts (queue, citations, files, terminal, tests). */
export function emitJobArtifacts(
  context: ArtifactContext,
  jobs: JobView[],
  logsList: ScanLogsView[],
): void {
  const { getImages, writer, queueItems, citations, fileNodes, emitProgress } = context
  const upsertQueueItem = (entry: AiQueueEntry) => {
    const idx = queueItems.findIndex((item) => item.id === entry.id)
    if (idx >= 0) {
      queueItems[idx] = entry
    } else {
      queueItems.push(entry)
    }
  }

  for (const job of jobs) {
    const img = getImages().find((i) => i.id === job.imageId)
    const ref = job.imageReference ?? img?.reference ?? `image-${job.imageId}`
    const scanners = job.scanners?.length ? job.scanners : ['trivy', 'grype']
    upsertQueueItem({
      id: `queue-job-${job.id}`,
      label: `Scan #${job.id} (${ref})`,
      detail: `${scanners.join(', ')} · ${job.status}`,
      status: job.status === 'FAILED' ? 'error' : job.status === 'COMPLETED' ? 'completed' : 'pending',
      timestamp: job.finishedAt ?? job.startedAt ?? job.createdAt,
    })
    if (!citations.some((c) => c.id === `job-${job.id}`)) {
      citations.push({
        id: `job-${job.id}`,
        label: `job #${job.id}`,
        kind: 'job',
        summary: `${ref} · ${scanners.join(', ')}`,
        status: job.status,
        to: `/images/${job.imageId}`,
      })
    }
    if (!fileNodes.some((f) => f.id === `folder-job-${job.id}`)) {
      fileNodes.push({
        id: `folder-job-${job.id}`,
        name: `job-${job.id}`,
        path: `/scans/job-${job.id}`,
        type: 'folder',
        children: [
          {
            id: `file-manifest-${job.id}`,
            name: 'scan-request.json',
            path: `/scans/job-${job.id}/scan-request.json`,
            type: 'file',
            meta: `${scanners.length} scanners`,
            content: JSON.stringify(
              { jobId: job.id, imageId: job.imageId, reference: ref, scanners },
              null,
              2,
            ),
          },
        ],
      })
    }

    const matchingLog = logsList.find((l) => l.jobId === job.id)
    if (matchingLog) {
      const terminalEntry: AiTerminalEntry = {
        id: `term-${job.id}`,
        jobId: job.id,
        title: `Scan #${job.id} (${ref})`,
        command: `$ tidecheck scan --job ${job.id} --scanners ${scanners.join(',')}`,
        status: matchingLog.status,
        content: matchingLog.content || '[tidecheck] Waiting for scanner stdout…',
        finished: matchingLog.finished,
      }
      writer.write({ type: 'data-terminal', data: terminalEntry })

      const testSuite: AiTestResultSuite = {
        id: `suite-${job.id}`,
        imageReference: ref,
        jobId: job.id,
        status: matchingLog.status,
        checks: scanners.map((scanner) => ({
          name: 'vulnerability-gate',
          scanner,
          passed: matchingLog.status !== 'FAILED',
          message:
            matchingLog.status === 'FAILED'
              ? 'Scanner reported execution failure; inspect terminal logs.'
              : matchingLog.status === 'COMPLETED'
                ? 'Analyzer completed cleanly and normalized findings.'
                : `Analyzer ${matchingLog.status.toLowerCase()} in worker queue.`,
          severitySummary: matchingLog.status,
        })),
      }
      writer.write({ type: 'data-test-results', data: testSuite })
    }
  }
  emitProgress()
}

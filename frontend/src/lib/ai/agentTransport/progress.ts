import { useDebounceFn, useIntervalFn } from '@vueuse/core'
import { apiFetch } from '@/api/client'
import { normalizePageView, type FindingView, type PageView } from '@/api/types'
import { buildFindingsSummary, isFinishedStatus } from './helpers'
import type { ScanWaitResult } from './types'
import type { JobView, ScanLogsView } from '@/api/types'
import { callMcpTool, McpUnavailableError } from '../mcpClient'

/**
 * The AI SDK MCP client does not surface progress notifications, so long-running scan
 * tools are polled through the REST API while the MCP call is in flight.
 */
function startScanProgressPolling(
  args: Record<string, unknown>,
  onProgress: (data: Record<string, unknown> | undefined) => void,
  signal?: AbortSignal,
): () => void {
  const jobId = typeof args.jobId === 'string' ? args.jobId : undefined
  const imageIds = Array.isArray(args.imageIds)
    ? args.imageIds.filter((value): value is string => typeof value === 'string')
    : []
  if (!jobId && imageIds.length === 0) {
    return () => {}
  }
  let stopped = false
  let inFlight = false
  const tick = async (): Promise<void> => {
    if (stopped || inFlight || signal?.aborted) return
    inFlight = true
    try {
      const jobs: JobView[] = []
      if (jobId) {
        jobs.push(await apiFetch<JobView>(`/scans/${jobId}`))
      }
      for (const imageId of imageIds) {
        const page = await apiFetch<{ items?: JobView[] }>(`/scans?imageId=${imageId}&limit=10`)
        jobs.push(...(page.items ?? []))
      }
      if (jobs.length === 0) return
      const logs: ScanLogsView[] = []
      for (const job of jobs) {
        try {
          logs.push(await apiFetch<ScanLogsView>(`/scans/${job.id}/logs?offset=0`))
        } catch {
          // A job without logs yet keeps the previous artifacts.
        }
      }
      onProgress({ jobs, logs })
    } catch {
      // Progress polling is best effort: the tool call still returns the final result.
    } finally {
      inFlight = false
    }
  }
  const collectDebounced = useDebounceFn(tick, 300, { maxWait: 1000 })
  const { pause } = useIntervalFn(() => {
    void collectDebounced()
  }, 2000)
  return () => {
    stopped = true
    pause()
    collectDebounced.cancel()
  }
}

export async function runMcpOrFallback<T>(
  toolName: string,
  args: Record<string, unknown>,
  fallback: () => Promise<T>,
  options?: {
    signal?: AbortSignal
    onProgress?: (data: Record<string, unknown> | undefined) => void
  },
): Promise<T> {
  const stopPolling = options?.onProgress
    ? startScanProgressPolling(args, options.onProgress, options.signal)
    : () => {}
  try {
    try {
      return await callMcpTool<T>(toolName, args, { signal: options?.signal })
    } catch (cause) {
      if (cause instanceof McpUnavailableError) {
        return await fallback()
      }
      throw cause
    }
  } finally {
    stopPolling()
  }
}

export interface FallbackPollingContext {
  pollIntervalMs: number
  signal?: AbortSignal
  emitJobArtifacts: (jobs: JobView[], logsList: ScanLogsView[]) => void
}

/** Polls the REST scan endpoints while an MCP scan call is in flight (fallback path). */
export async function pollJobsInFallback(
  context: FallbackPollingContext,
  initialJobs: JobView[],
  timeoutSeconds: number,
): Promise<ScanWaitResult> {
  let jobs = [...initialJobs]
  const pollInterval = context.pollIntervalMs
  const deadline = Date.now() + timeoutSeconds * 1000

  while (
    jobs.length > 0
    && !jobs.every((j) => isFinishedStatus(j.status))
    && Date.now() < deadline
    && !context.signal?.aborted
  ) {
    // Probe once before sleeping to detect mocked/offline endpoints immediately.
    const refreshed: JobView[] = []
    let canPoll = false
    for (const job of jobs) {
      const candidate = await apiFetch<JobView>(`/scans/${job.id}`).catch(() => null)
      if (candidate && typeof candidate === 'object' && !Array.isArray(candidate) && typeof candidate.status === 'string') {
        canPoll = true
        refreshed.push(candidate)
      } else {
        refreshed.push(job)
      }
    }
    if (!canPoll) {
      break
    }
    jobs = refreshed
    const logs = await Promise.all(
      jobs.map((job) =>
        apiFetch<ScanLogsView>(`/scans/${job.id}/logs?offset=0`).catch(() => ({
          jobId: job.id,
          status: job.status,
          offset: 0,
          content: '',
          finished: isFinishedStatus(job.status),
        })),
      ),
    )
    context.emitJobArtifacts(jobs, logs)
    if (jobs.every((j) => isFinishedStatus(j.status))) {
      break
    }
    await sleep(pollInterval, context.signal)
  }

  const completed = jobs.length > 0 && jobs.every((j) => isFinishedStatus(j.status))
  const logs = await Promise.all(
    jobs.map((job) =>
      apiFetch<ScanLogsView>(`/scans/${job.id}/logs?offset=0`).catch(() => ({
        jobId: job.id,
        status: job.status,
        offset: 0,
        content: '[tidecheck] Scan job queued; awaiting worker output…',
        finished: isFinishedStatus(job.status),
      })),
    ),
  )
  const collectedFindings: FindingView[] = []
  for (const job of jobs) {
    const raw = await apiFetch<PageView<FindingView> | FindingView[]>(
      `/findings?scanJobId=${job.id}`,
    ).catch(() => [])
    collectedFindings.push(...normalizePageView(raw).items)
  }
  return {
    jobs,
    completed,
    timedOut: !completed,
    logs,
    findingsSummary: buildFindingsSummary(collectedFindings),
  }
}
function sleep(ms: number, signal?: AbortSignal): Promise<void> {
  if (signal?.aborted) {
    return Promise.resolve()
  }
  return new Promise((resolve) => {
    const timer = setTimeout(() => {
      signal?.removeEventListener('abort', onAbort)
      resolve()
    }, ms)
    function onAbort() {
      clearTimeout(timer)
      resolve()
    }
    signal?.addEventListener('abort', onAbort, { once: true })
  })
}

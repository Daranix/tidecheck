import { useDebounceFn, useIntervalFn } from '@vueuse/core'
import { apiFetch } from '@/api/client'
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

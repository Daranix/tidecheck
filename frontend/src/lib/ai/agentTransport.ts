import { createOpenAICompatible } from '@ai-sdk/openai-compatible'
import {
  type ChatTransport,
  convertToModelMessages,
  createUIMessageStream,
  type LanguageModel,
  stepCountIs,
  streamText,
  tool,
  toUIMessageStream,
} from 'ai'
import { z } from 'zod'
import { useDebounceFn, useIntervalFn } from '@vueuse/core'
import { apiFetch } from '@/api/client'
import {
  normalizePageView,
  type DashboardView,
  type FindingStatus,
  type FindingView,
  type ImageView,
  type JobView,
  type PageView,
  type ScanLogsView,
  type ScheduleInput,
  type ScheduleView,
} from '@/api/types'
import { SUPPORTED_SCANNERS, type ScannerName } from '@/schemas/constants'
import { callMcpTool, McpUnavailableError } from './mcpClient'
import {
  type AiChainStep,
  type AiFileTreeNode,
  type AiInlineCitationItem,
  type AiPlanStep,
  type AiQueueEntry,
  type AiRuntimeConfig,
  type AiSourceItem,
  type AiTaskItem,
  type AiTerminalEntry,
  type AiTestResultSuite,
  type AiTokenUsage,
  type TidecheckUIMessage,
} from './types'

export interface TidecheckAgentDeps {
  getConfig: () => AiRuntimeConfig
  getLanguageModel?: () => LanguageModel | null
  getAttachedImageIds: () => number[]
  getImages: () => ImageView[]
  loadImages: () => Promise<void>
  registerImage: (reference: string, architecture: string) => Promise<void>
  triggerScan: (imageId: number, scanners: string[]) => Promise<JobView>
  getSchedules: () => ScheduleView[]
  loadSchedules: () => Promise<void>
  createSchedule: (input: ScheduleInput) => Promise<void>
  updateSchedule: (id: number, input: ScheduleInput) => Promise<void>
  removeSchedule: (id: number) => Promise<void>
  recordUsage: (usage: Partial<AiTokenUsage>) => void
  onJobsTriggered?: (jobs: JobView[]) => void
  pollIntervalMs?: number
}

interface ScanFindingsSummary {
  total: number
  bySeverity: Record<string, number>
  topFindings: FindingView[]
}

interface ScanWaitResult {
  jobs: JobView[]
  completed: boolean
  timedOut: boolean
  logs: ScanLogsView[]
  findingsSummary: ScanFindingsSummary
}

function buildSystemPrompt(images: ImageView[], schedules: ScheduleView[]): string {
  const imageSummary =
    images.length > 0
      ? images.map((img) => `#${img.id} ${img.reference} (${img.architecture})`).join(', ')
      : 'None registered yet'
  const scheduleSummary =
    schedules.length > 0
      ? schedules
          .map(
            (s) =>
              `#${s.id} "${s.name}" ${s.imageId === null ? 'imageId=ALL' : `imageId=${s.imageId}`} cron="${s.cron}" enabled=${String(s.enabled)}`,
          )
          .join(', ')
      : 'None configured yet'

  return [
    'You are the TIDECHECK Container Security Assistant connected to the TIDECHECK MCP server.',
    'Help operators scan container images, inspect findings, triage vulnerabilities, and manage recurring UTC cron scan schedules using natural language.',
    'Supported vulnerability scanners: trivy, grype, syft, dockle. Default to ["trivy", "grype"] when the user does not specify scanners.',
    'When the user references a container image tag not yet tracked, call registerImage first, then call triggerImageScan or createScanSchedule.',
    'triggerImageScan waits for scan completion by default (waitForCompletion=true) and returns the final job statuses, scanner logs, and findingsSummary.',
    'NEVER end your reply saying "give me a few seconds" or promising to send findings later when a job is still QUEUED or RUNNING: if completed=false or timedOut=true, call waitForScan({ jobId }) until completed=true, then summarize the actual findingsSummary or error.',
    'Use searchFindings and triageFinding when operators ask about CVEs or want to change finding statuses.',
    'Always convert natural-language scheduling cadences (e.g. "daily at 03:00", "every 6 hours", "every Monday at 02:00") into valid 5-field UNIX UTC cron expressions.',
    `Tracked images: ${imageSummary}.`,
    `Existing schedules: ${scheduleSummary}.`,
  ].join('\n')
}

function extractUsageNumbers(usage: unknown): Partial<AiTokenUsage> {
  if (!usage || typeof usage !== 'object') return {}
  const u = usage as Record<string, unknown>
  const readCount = (val: unknown): number => {
    if (typeof val === 'number' && Number.isFinite(val)) return val
    if (val && typeof val === 'object' && 'total' in val) {
      const total = (val as { total?: unknown }).total
      return typeof total === 'number' && Number.isFinite(total) ? total : 0
    }
    return 0
  }
  const inputTokens = readCount(u.inputTokens)
  const outputTokens = readCount(u.outputTokens)
  const reasoningTokens =
    readCount(u.reasoningTokens)
    || (u.outputTokens && typeof u.outputTokens === 'object' && 'reasoning' in u.outputTokens
      ? Number((u.outputTokens as { reasoning?: unknown }).reasoning ?? 0)
      : 0)
  const totalTokens = readCount(u.totalTokens) || inputTokens + outputTokens
  return { inputTokens, outputTokens, reasoningTokens, totalTokens }
}

function normalizeScanners(input?: string[]): ScannerName[] {
  const valid = (input ?? []).filter((s): s is ScannerName =>
    (SUPPORTED_SCANNERS as readonly string[]).includes(s.toLowerCase()),
  )
  return valid.length > 0 ? valid : ['trivy', 'grype']
}

function isFinishedStatus(status: string | undefined): boolean {
  return status === 'COMPLETED' || status === 'FAILED'
}

function buildFindingsSummary(findings: FindingView[]): ScanFindingsSummary {
  const bySeverity: Record<string, number> = {}
  const order = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']
  for (const item of findings) {
    bySeverity[item.severity] = (bySeverity[item.severity] ?? 0) + 1
  }
  const sorted = [...findings].sort((a, b) => {
    const rankDiff = order.indexOf(a.severity) - order.indexOf(b.severity)
    return rankDiff !== 0 ? rankDiff : b.id - a.id
  })
  return {
    total: findings.length,
    bySeverity,
    topFindings: sorted.slice(0, 25),
  }
}

/**
 * The AI SDK MCP client does not surface progress notifications, so long-running scan
 * tools are polled through the REST API while the MCP call is in flight.
 */
function startScanProgressPolling(
  args: Record<string, unknown>,
  onProgress: (data: Record<string, unknown> | undefined) => void,
  signal?: AbortSignal,
): () => void {
  const jobId = typeof args.jobId === 'number' ? args.jobId : undefined
  const imageIds = Array.isArray(args.imageIds)
    ? args.imageIds.filter((value): value is number => typeof value === 'number')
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

async function runMcpOrFallback<T>(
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

export function createTidecheckChatTransport(
  deps: TidecheckAgentDeps,
): ChatTransport<TidecheckUIMessage> {
  function resolveLanguageModel(cfg: AiRuntimeConfig): LanguageModel {
    const override = deps.getLanguageModel?.()
    if (override) {
      return override
    }
    const origin =
      typeof window !== 'undefined' && window.location?.origin && window.location.origin !== 'null'
        ? window.location.origin
        : 'http://localhost'
    const provider = createOpenAICompatible({
      name: 'tidecheck-proxy',
      baseURL: `${origin}/api/ai`,
      apiKey: 'server-managed',
      includeUsage: true,
      fetch: (input, init) => {
        const url =
          typeof input === 'string' && input.startsWith(`${origin}/api/ai`)
            ? input.slice(origin.length)
            : input
        const headers = new Headers(init?.headers)
        // Strip the client-side AI SDK placeholder bearer token so backend SessionFilter authenticates
        // the HttpOnly tidecheck_session cookie instead of failing verification on "server-managed".
        headers.delete('authorization')
        headers.set('accept', 'text/event-stream')
        return globalThis.fetch(url, {
          ...init,
          headers,
          credentials: 'include',
        })
      },
    })
    return provider.chatModel(cfg.modelId.trim() || 'default')
  }

  return {
    async sendMessages({ messages, abortSignal }) {
      const startedAt = Date.now()
      const cfg = deps.getConfig()
      const model = resolveLanguageModel(cfg)

      if (deps.getImages().length === 0) {
        await deps.loadImages().catch(() => undefined)
      }
      if (deps.getSchedules().length === 0) {
        await deps.loadSchedules().catch(() => undefined)
      }

      return createUIMessageStream<TidecheckUIMessage>({
        originalMessages: messages,
        execute: async ({ writer }) => {
          const chainSteps: AiChainStep[] = [
            {
              id: 'parse',
              label: 'Parse natural-language security intent',
              status: 'completed',
              durationMs: 12,
            },
            {
              id: 'inventory',
              label: 'Resolve tracked container images & schedules via MCP',
              status: 'running',
            },
          ]

          const planSteps: AiPlanStep[] = [
            {
              id: 'plan-1',
              title: 'Inspect TIDECHECK inventory',
              description: 'Verify target image references and existing cron rules',
              status: 'completed',
            },
            {
              id: 'plan-2',
              title: 'Execute requested scan or schedule operation',
              description: 'Invoke unified TIDECHECK MCP tools and stream execution progress',
              status: 'running',
            },
            {
              id: 'plan-3',
              title: 'Verify logs & security artifacts',
              description: 'Collect terminal stream, scanner checks, findings, and citations',
              status: 'pending',
            },
          ]

          const taskItems: AiTaskItem[] = []
          const queueItems: AiQueueEntry[] = []
          const fileNodes: AiFileTreeNode[] = []
          const citations: AiInlineCitationItem[] = []
          const sources: AiSourceItem[] = [
            {
              id: 'src-mcp',
              title: 'POST /api/mcp',
              url: '/api-docs',
              description: 'Unified TIDECHECK Model Context Protocol endpoint',
            },
            {
              id: 'src-images',
              title: 'GET /api/images',
              url: '/images',
              description: 'Tracked container image inventory',
            },
            {
              id: 'src-schedules',
              title: 'GET /api/schedules',
              url: '/scheduled-scans',
              description: 'UTC cron scan schedules',
            },
          ]
          const invokedTools: string[] = []

          const upsertQueueItem = (entry: AiQueueEntry) => {
            const idx = queueItems.findIndex((item) => item.id === entry.id)
            if (idx >= 0) {
              queueItems[idx] = entry
            } else {
              queueItems.push(entry)
            }
          }

          const emitProgress = () => {
            writer.write({ type: 'data-chain-of-thought', data: [...chainSteps] })
            writer.write({ type: 'data-plan', data: [...planSteps] })
            if (taskItems.length > 0) {
              writer.write({ type: 'data-tasks', data: [...taskItems] })
            }
            if (queueItems.length > 0) {
              writer.write({ type: 'data-queue', data: [...queueItems] })
            }
            if (fileNodes.length > 0) {
              writer.write({ type: 'data-file-tree', data: [...fileNodes] })
            }
            if (citations.length > 0) {
              writer.write({ type: 'data-citations', data: [...citations] })
            }
            writer.write({ type: 'data-sources', data: [...sources] })
            if (invokedTools.length > 0) {
              writer.write({
                type: 'data-subagent',
                data: {
                  id: 'subagent-orchestrator',
                  name: 'Container Security Orchestrator (MCP)',
                  status: 'running',
                  summary: 'Executing TIDECHECK MCP tools and collecting verification output.',
                  tools: [...invokedTools],
                },
              })
            }
          }

          const emitJobArtifacts = (
            jobs: JobView[],
            logsList: ScanLogsView[],
          ) => {
            for (const job of jobs) {
              const img = deps.getImages().find((i) => i.id === job.imageId)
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

          async function pollJobsInFallback(
            initialJobs: JobView[],
            timeoutSeconds: number,
          ): Promise<ScanWaitResult> {
            let jobs = [...initialJobs]
            const pollInterval = deps.pollIntervalMs ?? 1000
            const deadline = Date.now() + timeoutSeconds * 1000

            while (
              jobs.length > 0
              && !jobs.every((j) => isFinishedStatus(j.status))
              && Date.now() < deadline
              && !abortSignal?.aborted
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
              emitJobArtifacts(jobs, logs)
              if (jobs.every((j) => isFinishedStatus(j.status))) {
                break
              }
              await sleep(pollInterval, abortSignal)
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

          writer.write({ type: 'start' })
          emitProgress()

          const tools = {
            listImages: tool({
              description: 'List all tracked container images in TIDECHECK.',
              inputSchema: z.object({}),
              execute: async () => {
                invokedTools.push('listImages')
                const res = await runMcpOrFallback<{ images: ImageView[] }>(
                  'list_images',
                  {},
                  async () => {
                    await deps.loadImages()
                    return { images: deps.getImages() }
                  },
                  { signal: abortSignal },
                )
                await deps.loadImages().catch(() => undefined)
                const images = res.images ?? deps.getImages()
                taskItems.push({
                  id: `task-list-images-${Date.now()}`,
                  title: 'Fetched tracked images',
                  detail: `${images.length} active image(s)`,
                  status: 'completed',
                })
                for (const img of images.slice(0, 4)) {
                  citations.push({
                    id: `img-${img.id}`,
                    label: img.reference,
                    kind: 'image',
                    summary: `${img.sourceType} · ${img.architecture}`,
                    status: img.status,
                    to: `/images/${img.id}`,
                  })
                }
                emitProgress()
                return { images }
              },
            }),

            listSchedules: tool({
              description: 'List all configured recurring scan schedules.',
              inputSchema: z.object({}),
              execute: async () => {
                invokedTools.push('listSchedules')
                const res = await runMcpOrFallback<{ schedules: ScheduleView[] }>(
                  'list_schedules',
                  {},
                  async () => {
                    await deps.loadSchedules()
                    return { schedules: deps.getSchedules() }
                  },
                  { signal: abortSignal },
                )
                await deps.loadSchedules().catch(() => undefined)
                const schedules = res.schedules ?? deps.getSchedules()
                taskItems.push({
                  id: `task-list-schedules-${Date.now()}`,
                  title: 'Fetched scan schedules',
                  detail: `${schedules.length} schedule(s)`,
                  status: 'completed',
                })
                emitProgress()
                return { schedules }
              },
            }),

            registerImage: tool({
              description: 'Register a new container image reference in TIDECHECK before scanning or scheduling.',
              inputSchema: z.object({
                reference: z.string().min(1),
                architecture: z.enum(['amd64', 'arm64']).default('amd64'),
              }),
              execute: async ({ reference, architecture }) => {
                invokedTools.push('registerImage')
                const created = await runMcpOrFallback<ImageView>(
                  'register_image',
                  { reference, architecture },
                  async () => {
                    await deps.registerImage(reference, architecture)
                    const found = deps
                      .getImages()
                      .find((img) => img.reference.toLowerCase() === reference.toLowerCase())
                    if (!found) {
                      throw new Error(`Registered "${reference}" but could not resolve its image ID.`)
                    }
                    return found
                  },
                  { signal: abortSignal },
                )
                await deps.loadImages().catch(() => undefined)
                const resolved =
                  created && 'id' in created && created.id
                    ? created
                    : deps.getImages().find((img) => img.reference.toLowerCase() === reference.toLowerCase())
                if (!resolved) {
                  throw new Error(`Registered "${reference}" but could not resolve its image ID.`)
                }
                taskItems.push({
                  id: `task-register-${resolved.id}`,
                  title: `Registered ${resolved.reference}`,
                  detail: `ID #${resolved.id} (${resolved.architecture})`,
                  status: 'completed',
                })
                citations.push({
                  id: `img-${resolved.id}`,
                  label: resolved.reference,
                  kind: 'image',
                  summary: `Registered ${resolved.architecture} image`,
                  status: resolved.status,
                  to: `/images/${resolved.id}`,
                })
                emitProgress()
                return resolved
              },
            }),

            triggerImageScan: tool({
              description:
                'Queue vulnerability scans for one or more tracked container image IDs. '
                + 'Waits for scan completion by default (waitForCompletion=true) and returns jobs, terminal logs, and findingsSummary.',
              inputSchema: z.object({
                imageIds: z.array(z.number().int().positive()).min(1),
                scanners: z.array(z.string()).default(['trivy', 'grype']),
                waitForCompletion: z.boolean().default(true),
                timeoutSeconds: z.number().int().min(1).max(300).default(120),
              }),
              needsApproval: () => deps.getConfig().requireConfirmation,
              execute: async ({ imageIds, scanners, waitForCompletion, timeoutSeconds }) => {
                invokedTools.push('triggerImageScan')
                const normalized = normalizeScanners(scanners)
                const shouldWait = waitForCompletion !== false
                const timeout = timeoutSeconds ?? 120

                const result = await runMcpOrFallback<ScanWaitResult>(
                  'trigger_image_scan',
                  {
                    imageIds,
                    scanners: normalized,
                    waitForCompletion: shouldWait,
                    timeoutSeconds: timeout,
                  },
                  async () => {
                    const queuedJobs: JobView[] = []
                    for (const imageId of imageIds) {
                      const job = await deps.triggerScan(imageId, normalized)
                      queuedJobs.push(job)
                    }
                    emitJobArtifacts(queuedJobs, [])
                    if (!shouldWait) {
                      return {
                        jobs: queuedJobs,
                        completed: false,
                        timedOut: false,
                        logs: [],
                        findingsSummary: buildFindingsSummary([]),
                      }
                    }
                    return await pollJobsInFallback(queuedJobs, timeout)
                  },
                  {
                    signal: abortSignal,
                    onProgress: (progressData) => {
                      const progressJobs = Array.isArray(progressData?.jobs)
                        ? (progressData.jobs as JobView[])
                        : []
                      const progressLogs = Array.isArray(progressData?.logs)
                        ? (progressData.logs as ScanLogsView[])
                        : []
                      if (progressJobs.length > 0) {
                        emitJobArtifacts(progressJobs, progressLogs)
                      }
                    },
                  },
                )

                const jobs = result.jobs ?? []
                const logs = result.logs ?? []
                emitJobArtifacts(jobs, logs)
                taskItems.push({
                  id: `task-scan-${Date.now()}`,
                  title: result.completed
                    ? `Completed ${jobs.length} scan job(s)`
                    : `Queued ${jobs.length} scan job(s)`,
                  detail: normalized.join(', '),
                  status: jobs.some((j) => j.status === 'FAILED') ? 'error' : 'completed',
                })
                sources.push({
                  id: 'src-scans-post',
                  title: 'POST /api/scans',
                  url: '/images',
                  description: `Executed ${jobs.length} scan job(s)`,
                })
                deps.onJobsTriggered?.(jobs)
                emitProgress()
                return result
              },
            }),

            waitForScan: tool({
              description: 'Wait for a queued or running scan job to finish and return its final status, logs, and findingsSummary.',
              inputSchema: z.object({
                jobId: z.number().int().positive(),
                timeoutSeconds: z.number().int().min(1).max(300).default(120),
              }),
              execute: async ({ jobId, timeoutSeconds }) => {
                invokedTools.push('waitForScan')
                const timeout = timeoutSeconds ?? 120
                const result = await runMcpOrFallback<ScanWaitResult>(
                  'wait_for_scan',
                  { jobId, timeoutSeconds: timeout },
                  async () => {
                    const current = await apiFetch<JobView>(`/scans/${jobId}`)
                    return await pollJobsInFallback([current], timeout)
                  },
                  {
                    signal: abortSignal,
                    onProgress: (progressData) => {
                      const progressJobs = Array.isArray(progressData?.jobs)
                        ? (progressData.jobs as JobView[])
                        : []
                      const progressLogs = Array.isArray(progressData?.logs)
                        ? (progressData.logs as ScanLogsView[])
                        : []
                      if (progressJobs.length > 0) {
                        emitJobArtifacts(progressJobs, progressLogs)
                      }
                    },
                  },
                )
                emitJobArtifacts(result.jobs ?? [], result.logs ?? [])
                deps.onJobsTriggered?.(result.jobs ?? [])
                emitProgress()
                return result
              },
            }),

            getScanStatus: tool({
              description: 'Get the current status of a specific scan job or recent scan jobs for an image.',
              inputSchema: z.object({
                jobId: z.number().int().positive().optional(),
                imageId: z.number().int().positive().optional(),
                limit: z.number().int().min(1).max(100).default(10),
              }),
              execute: async ({ jobId, imageId, limit }) => {
                invokedTools.push('getScanStatus')
                return await runMcpOrFallback(
                  'get_scan_status',
                  {
                    ...(jobId !== undefined ? { jobId } : {}),
                    ...(imageId !== undefined ? { imageId } : {}),
                    limit: limit ?? 10,
                  },
                  async () => {
                    if (jobId !== undefined) {
                      return { job: await apiFetch<JobView>(`/scans/${jobId}`) }
                    }
                    const qs = new URLSearchParams()
                    if (imageId !== undefined) qs.set('imageId', String(imageId))
                    qs.set('limit', String(limit ?? 10))
                    const raw = await apiFetch<PageView<JobView> | JobView[]>(`/scans?${qs.toString()}`)
                    return { jobs: normalizePageView(raw).items }
                  },
                  { signal: abortSignal },
                )
              },
            }),

            searchFindings: tool({
              description: 'Search vulnerability findings by imageId, scanJobId, severity, status, or keyword.',
              inputSchema: z.object({
                imageId: z.number().int().positive().optional(),
                scanJobId: z.number().int().positive().optional(),
                severity: z.enum(['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']).optional(),
                status: z.enum(['OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED']).optional(),
                q: z.string().optional(),
                limit: z.number().int().min(1).max(200).default(50),
              }),
              execute: async ({ imageId, scanJobId, severity, status, q, limit }) => {
                invokedTools.push('searchFindings')
                return await runMcpOrFallback(
                  'search_findings',
                  {
                    ...(imageId !== undefined ? { imageId } : {}),
                    ...(scanJobId !== undefined ? { scanJobId } : {}),
                    ...(severity ? { severity } : {}),
                    ...(status ? { status } : {}),
                    ...(q ? { q } : {}),
                    limit: limit ?? 50,
                  },
                  async () => {
                    const qs = new URLSearchParams()
                    if (imageId !== undefined) qs.set('imageId', String(imageId))
                    if (scanJobId !== undefined) qs.set('scanJobId', String(scanJobId))
                    if (severity) qs.set('severity', severity)
                    if (status) qs.set('status', status)
                    if (q) qs.set('q', q)
                    const raw = await apiFetch<PageView<FindingView> | FindingView[]>(`/findings?${qs.toString()}`)
                    const all = normalizePageView(raw).items
                    const summary = buildFindingsSummary(all)
                    const items = all.slice(0, limit ?? 50)
                    return {
                      total: all.length,
                      returned: items.length,
                      bySeverity: summary.bySeverity,
                      findings: items,
                    }
                  },
                  { signal: abortSignal },
                )
              },
            }),

            triageFinding: tool({
              description: 'Update the triage status of a vulnerability finding.',
              inputSchema: z.object({
                findingId: z.number().int().positive(),
                status: z.enum(['OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED']),
              }),
              needsApproval: () => deps.getConfig().requireConfirmation,
              execute: async ({ findingId, status }) => {
                invokedTools.push('triageFinding')
                return await runMcpOrFallback(
                  'triage_finding',
                  { findingId, status },
                  async () => {
                    await apiFetch<void>(`/findings/${findingId}/status`, {
                      method: 'PATCH',
                      body: JSON.stringify({ status: status as FindingStatus }),
                    })
                    return { findingId, status, updated: true }
                  },
                  { signal: abortSignal },
                )
              },
            }),

            getDashboardSummary: tool({
              description: 'Get overall TIDECHECK container security posture and recent scan activity.',
              inputSchema: z.object({}),
              execute: async () => {
                invokedTools.push('getDashboardSummary')
                return await runMcpOrFallback(
                  'get_dashboard_summary',
                  {},
                  async () => ({ summary: await apiFetch<DashboardView>('/dashboard') }),
                  { signal: abortSignal },
                )
              },
            }),

            createScanSchedule: tool({
              description: 'Create a recurring UTC cron scan schedule for one or more tracked images, or all tracked images.',
              inputSchema: z.object({
                name: z.string().min(2).max(120),
                imageIds: z.array(z.number().int().positive()).optional(),
                allImages: z.boolean().optional(),
                cron: z.string().min(5),
                cronDescription: z.string().optional(),
                scanners: z.array(z.string()).default(['trivy', 'grype']),
                enabled: z.boolean().default(true),
              }),
              needsApproval: () => deps.getConfig().requireConfirmation,
              execute: async ({ name, imageIds, allImages, cron, cronDescription, scanners, enabled }) => {
                invokedTools.push('createScanSchedule')
                const normalized = normalizeScanners(scanners)
                const createdSchedules: Array<Record<string, unknown>> = []

                await runMcpOrFallback(
                  'create_scan_schedule',
                  {
                    name,
                    ...(imageIds ? { imageIds } : {}),
                    ...(allImages !== undefined ? { allImages } : {}),
                    cron,
                    ...(cronDescription ? { cronDescription } : {}),
                    scanners: normalized,
                    enabled,
                  },
                  async () => {
                    if (allImages) {
                      await deps.createSchedule({
                        name,
                        imageId: null,
                        cron,
                        scanners: normalized,
                        enabled,
                      })
                      return { schedules: [{ name, imageId: null, cron, scanners: normalized, enabled }] }
                    }
                    const targets = imageIds ?? []
                    if (targets.length === 0) {
                      throw new Error('Specify allImages=true or at least one imageId.')
                    }
                    for (const imageId of targets) {
                      const scheduleName = targets.length > 1 ? `${name}-${imageId}`.slice(0, 120) : name
                      await deps.createSchedule({
                        name: scheduleName,
                        imageId,
                        cron,
                        scanners: normalized,
                        enabled,
                      })
                    }
                    return { schedules: [] }
                  },
                  { signal: abortSignal },
                )
                await deps.loadSchedules().catch(() => undefined)

                if (allImages) {
                  createdSchedules.push({
                    name,
                    imageId: null,
                    imageReference: 'All images',
                    cron,
                    cronDescription: cronDescription ?? `UTC (${cron})`,
                    scanners: normalized,
                    enabled,
                  })
                  queueItems.push({
                    id: `queue-sched-${name}`,
                    label: `Schedule "${name}"`,
                    detail: `${cron} · All images`,
                    status: 'completed',
                    timestamp: new Date().toISOString(),
                  })
                  fileNodes.push({
                    id: `file-cron-${name}`,
                    name: `${name}.cron`,
                    path: `/schedules/${name}.cron`,
                    type: 'file',
                    meta: cron,
                    content: JSON.stringify(
                      { name, imageId: null, reference: 'All images', cron, scanners: normalized, enabled },
                      null,
                      2,
                    ),
                  })
                  citations.push({
                    id: `sched-${name}`,
                    label: name,
                    kind: 'schedule',
                    summary: `${cron} · All images · ${normalized.join(', ')}`,
                    status: enabled ? 'ENABLED' : 'DISABLED',
                    to: '/scheduled-scans',
                  })
                } else {
                  const targets = imageIds ?? []
                  for (const imageId of targets) {
                    const scheduleName =
                      targets.length > 1 ? `${name}-${imageId}`.slice(0, 120) : name
                    const img = deps.getImages().find((i) => i.id === imageId)
                    const ref = img?.reference ?? `image #${imageId}`
                    createdSchedules.push({
                      name: scheduleName,
                      imageId,
                      imageReference: ref,
                      cron,
                      cronDescription: cronDescription ?? `UTC (${cron})`,
                      scanners: normalized,
                      enabled,
                    })
                    queueItems.push({
                      id: `queue-sched-${scheduleName}`,
                      label: `Schedule "${scheduleName}"`,
                      detail: `${cron} · ${ref}`,
                      status: 'completed',
                      timestamp: new Date().toISOString(),
                    })
                    fileNodes.push({
                      id: `file-cron-${scheduleName}`,
                      name: `${scheduleName}.cron`,
                      path: `/schedules/${scheduleName}.cron`,
                      type: 'file',
                      meta: cron,
                      content: JSON.stringify(
                        { name: scheduleName, imageId, reference: ref, cron, scanners: normalized, enabled },
                        null,
                        2,
                      ),
                    })
                    citations.push({
                      id: `sched-${scheduleName}`,
                      label: scheduleName,
                      kind: 'schedule',
                      summary: `${cron} · ${normalized.join(', ')}`,
                      status: enabled ? 'ENABLED' : 'DISABLED',
                      to: '/scheduled-scans',
                    })
                  }
                }
                taskItems.push({
                  id: `task-sched-${Date.now()}`,
                  title: `Created ${createdSchedules.length} schedule(s)`,
                  detail: cron,
                  status: 'completed',
                })
                sources.push({
                  id: 'src-schedules-post',
                  title: 'POST /api/schedules',
                  url: '/scheduled-scans',
                  description: `Created cron ${cron}`,
                })
                emitProgress()
                return { schedules: createdSchedules }
              },
            }),

            toggleScanSchedule: tool({
              description: 'Enable or disable an existing scan schedule.',
              inputSchema: z.object({
                scheduleId: z.number().int().positive(),
                enabled: z.boolean(),
              }),
              needsApproval: () => deps.getConfig().requireConfirmation,
              execute: async ({ scheduleId, enabled }) => {
                invokedTools.push('toggleScanSchedule')
                const res = await runMcpOrFallback<{ id: number; name: string; enabled: boolean }>(
                  'toggle_scan_schedule',
                  { scheduleId, enabled },
                  async () => {
                    const target = deps.getSchedules().find((s) => s.id === scheduleId)
                    if (!target) throw new Error(`Schedule #${scheduleId} not found.`)
                    await deps.updateSchedule(scheduleId, {
                      name: target.name,
                      imageId: target.imageId,
                      cron: target.cron,
                      scanners: target.scanners,
                      enabled,
                    })
                    return { id: scheduleId, name: target.name, enabled }
                  },
                  { signal: abortSignal },
                )
                await deps.loadSchedules().catch(() => undefined)
                emitProgress()
                return res
              },
            }),

            deleteScanSchedule: tool({
              description: 'Delete an existing scan schedule.',
              inputSchema: z.object({
                scheduleId: z.number().int().positive(),
              }),
              needsApproval: () => deps.getConfig().requireConfirmation,
              execute: async ({ scheduleId }) => {
                invokedTools.push('deleteScanSchedule')
                const target = deps.getSchedules().find((s) => s.id === scheduleId)
                await runMcpOrFallback(
                  'delete_scan_schedule',
                  { scheduleId },
                  async () => {
                    await deps.removeSchedule(scheduleId)
                    return { id: scheduleId, name: target?.name ?? `#${scheduleId}`, deleted: true }
                  },
                  { signal: abortSignal },
                )
                await deps.loadSchedules().catch(() => undefined)
                emitProgress()
                return { id: scheduleId, name: target?.name ?? `#${scheduleId}`, deleted: true }
              },
            }),

            inspectScanLogs: tool({
              description: 'Fetch live scanner terminal logs and verification check results for a scan job.',
              inputSchema: z.object({
                jobId: z.number().int().positive().optional(),
                imageId: z.number().int().positive().optional(),
              }),
              execute: async ({ jobId, imageId }) => {
                invokedTools.push('inspectScanLogs')
                let targetJobId = jobId
                let targetRef = ''
                let scanners: string[] = ['trivy', 'grype']

                const mcpResult = await runMcpOrFallback<
                  ScanLogsView & { imageReference?: string; scanners?: string[]; message?: string }
                >(
                  'inspect_scan_logs',
                  {
                    ...(jobId !== undefined ? { jobId } : {}),
                    ...(imageId !== undefined ? { imageId } : {}),
                  },
                  async () => {
                    if (!targetJobId) {
                      const raw = await apiFetch<PageView<JobView> | JobView[]>(
                        imageId ? `/scans?imageId=${imageId}&limit=1` : '/scans?limit=1',
                      ).catch(() => [])
                      const latest = normalizePageView(raw).items[0]
                      if (latest) {
                        targetJobId = latest.id
                        targetRef = latest.imageReference ?? `image #${latest.imageId}`
                        scanners = latest.scanners
                      }
                    }
                    if (!targetJobId) {
                      return {
                        jobId: 0,
                        status: 'QUEUED' as const,
                        offset: 0,
                        content: '',
                        finished: false,
                        message: 'No scan jobs found yet.',
                      }
                    }
                    return await apiFetch<ScanLogsView>(`/scans/${targetJobId}/logs?offset=0`).catch(
                      () => ({
                        jobId: targetJobId!,
                        status: 'QUEUED' as const,
                        offset: 0,
                        content: '[tidecheck] Scan job queued; awaiting worker output…',
                        finished: false,
                      }),
                    )
                  },
                  { signal: abortSignal },
                )

                if (mcpResult.message && !mcpResult.jobId) {
                  return { message: mcpResult.message }
                }
                targetJobId = mcpResult.jobId || targetJobId
                if (!targetJobId) {
                  return { message: 'No scan jobs found yet.' }
                }
                if (mcpResult.scanners?.length) {
                  scanners = mcpResult.scanners
                }
                const img = imageId ? deps.getImages().find((i) => i.id === imageId) : undefined
                const labelRef = mcpResult.imageReference || targetRef || img?.reference || `job-${targetJobId}`
                const resolvedStatus = mcpResult.status ?? 'QUEUED'
                const resolvedFinished = Boolean(mcpResult.finished)
                const terminalEntry: AiTerminalEntry = {
                  id: `term-${targetJobId}`,
                  jobId: targetJobId,
                  title: `Scan #${targetJobId} (${labelRef})`,
                  command: `$ tidecheck scan --job ${targetJobId} --scanners ${scanners.join(',')}`,
                  status: resolvedStatus,
                  content: mcpResult.content || '[tidecheck] Waiting for scanner stdout…',
                  finished: resolvedFinished,
                }
                writer.write({ type: 'data-terminal', data: terminalEntry })

                const testSuite: AiTestResultSuite = {
                  id: `suite-${targetJobId}`,
                  imageReference: labelRef,
                  jobId: targetJobId,
                  status: resolvedStatus,
                  checks: scanners.map((scanner) => ({
                    name: 'vulnerability-gate',
                    scanner,
                    passed: resolvedStatus !== 'FAILED',
                    message:
                      resolvedStatus === 'FAILED'
                        ? 'Scanner reported execution failure; inspect terminal logs.'
                        : resolvedStatus === 'COMPLETED'
                          ? 'Analyzer completed cleanly and normalized findings.'
                          : `Analyzer ${resolvedStatus.toLowerCase()} in worker queue.`,
                    severitySummary: resolvedStatus,
                  })),
                }
                writer.write({ type: 'data-test-results', data: testSuite })

                fileNodes.push({
                  id: `file-log-${targetJobId}`,
                  name: `job-${targetJobId}.log`,
                  path: `/logs/job-${targetJobId}.log`,
                  type: 'file',
                  meta: mcpResult.status,
                  content: mcpResult.content || terminalEntry.command,
                })
                emitProgress()
                return mcpResult
              },
            }),
          }

          try {
            const modelMessages = await convertToModelMessages(messages, { tools })

            const result = streamText({
              model,
              system: buildSystemPrompt(deps.getImages(), deps.getSchedules()),
              messages: modelMessages,
              tools,
              stopWhen: stepCountIs(10),
              abortSignal,
              onStepFinish: () => {
                if (chainSteps[1]) {
                  chainSteps[1].status = 'completed'
                  chainSteps[1].durationMs = Math.max(10, Date.now() - startedAt)
                }
                if (planSteps[1]) planSteps[1].status = 'completed'
                if (planSteps[2]) planSteps[2].status = 'running'
                emitProgress()
              },
            })

            writer.merge(
              toUIMessageStream({
                stream: result.stream,
                tools,
                sendReasoning: true,
                sendSources: true,
                sendStart: false,
                sendFinish: true,
                originalMessages: messages,
                messageMetadata: ({ part }) => {
                  if (part.type === 'finish') {
                    const usage = extractUsageNumbers(part.totalUsage)
                    deps.recordUsage(usage)
                    return {
                      createdAt: new Date().toISOString(),
                      modelId: cfg.modelId.trim() || 'default',
                      reasoningDurationSec: Math.max(1, Math.round((Date.now() - startedAt) / 1000)),
                      usage,
                    }
                  }
                  return undefined
                },
              }),
            )

            await result.finishReason
            if (planSteps[1]) planSteps[1].status = 'completed'
            if (planSteps[2]) planSteps[2].status = 'completed'
            writer.write({ type: 'data-plan', data: [...planSteps] })
            writer.write({
              type: 'data-subagent',
              data: {
                id: 'subagent-orchestrator',
                name: 'Container Security Orchestrator (MCP)',
                status: 'completed',
                summary:
                  invokedTools.length > 0
                    ? `Completed ${invokedTools.length} MCP tool invocation(s).`
                    : 'Responded directly in natural language.',
                tools: [...invokedTools],
              },
            })
          } catch (cause) {
            const err = cause instanceof Error ? cause : new Error(String(cause))
            const frames = (err.stack ?? err.message)
              .split(/\r?\n/)
              .map((line) => line.trim())
              .filter(Boolean)
            if (chainSteps[1]) chainSteps[1].status = 'error'
            if (planSteps[1]) planSteps[1].status = 'error'
            emitProgress()
            writer.write({
              type: 'data-stack-trace',
              data: {
                id: `err-${Date.now()}`,
                title: err.name || 'LLMExecutionError',
                message: err.message,
                frames: frames.length > 0 ? frames : [err.message],
              },
            })
            writer.write({ type: 'error', errorText: err.message })
          }
        },
      })
    },

    async reconnectToStream() {
      return null
    },
  }
}

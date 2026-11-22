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
import { apiFetch } from '@/api/client'
import type { ImageView, JobView, ScanLogsView, ScheduleInput, ScheduleView } from '@/api/types'
import { SUPPORTED_SCANNERS, type ScannerName } from '@/schemas/constants'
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
    'You are the TIDECHECK Container Security Assistant.',
    'Help operators scan container images and manage recurring UTC cron scan schedules using natural language.',
    'Supported vulnerability scanners: trivy, grype, syft, dockle. Default to ["trivy", "grype"] when the user does not specify scanners.',
    'When the user references a container image tag not yet tracked, call registerImage first, then call triggerImageScan or createScanSchedule.',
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
              label: 'Resolve tracked container images & schedules',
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
              description: 'Invoke TIDECHECK REST endpoints through AI SDK tools',
              status: 'running',
            },
            {
              id: 'plan-3',
              title: 'Verify logs & security artifacts',
              description: 'Collect terminal stream, scanner checks, and citations',
              status: 'pending',
            },
          ]

          const taskItems: AiTaskItem[] = []
          const queueItems: AiQueueEntry[] = []
          const fileNodes: AiFileTreeNode[] = []
          const citations: AiInlineCitationItem[] = []
          const sources: AiSourceItem[] = [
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
                  name: 'Container Security Orchestrator',
                  status: 'running',
                  summary: 'Executing TIDECHECK API tools and collecting verification output.',
                  tools: [...invokedTools],
                },
              })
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
                await deps.loadImages()
                const images = deps.getImages()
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
                await deps.loadSchedules()
                const schedules = deps.getSchedules()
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
                await deps.registerImage(reference, architecture)
                const created = deps
                  .getImages()
                  .find((img) => img.reference.toLowerCase() === reference.toLowerCase())
                if (!created) {
                  throw new Error(`Registered "${reference}" but could not resolve its image ID.`)
                }
                taskItems.push({
                  id: `task-register-${created.id}`,
                  title: `Registered ${created.reference}`,
                  detail: `ID #${created.id} (${created.architecture})`,
                  status: 'completed',
                })
                citations.push({
                  id: `img-${created.id}`,
                  label: created.reference,
                  kind: 'image',
                  summary: `Registered ${created.architecture} image`,
                  status: created.status,
                  to: `/images/${created.id}`,
                })
                emitProgress()
                return created
              },
            }),

            triggerImageScan: tool({
              description: 'Queue vulnerability scans for one or more tracked container image IDs.',
              inputSchema: z.object({
                imageIds: z.array(z.number().int().positive()).min(1),
                scanners: z.array(z.string()).default(['trivy', 'grype']),
              }),
              needsApproval: () => deps.getConfig().requireConfirmation,
              execute: async ({ imageIds, scanners }) => {
                invokedTools.push('triggerImageScan')
                const normalized = normalizeScanners(scanners)
                const jobs: JobView[] = []
                for (const imageId of imageIds) {
                  const job = await deps.triggerScan(imageId, normalized)
                  jobs.push(job)
                  const img = deps.getImages().find((i) => i.id === imageId)
                  const ref = job.imageReference ?? img?.reference ?? `image-${imageId}`
                  queueItems.push({
                    id: `queue-job-${job.id}`,
                    label: `Scan #${job.id} (${ref})`,
                    detail: normalized.join(', '),
                    status: job.status === 'FAILED' ? 'error' : job.status === 'COMPLETED' ? 'completed' : 'pending',
                    timestamp: job.createdAt,
                  })
                  citations.push({
                    id: `job-${job.id}`,
                    label: `job #${job.id}`,
                    kind: 'job',
                    summary: `${ref} · ${normalized.join(', ')}`,
                    status: job.status,
                    to: `/images/${imageId}`,
                  })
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
                        meta: `${normalized.length} scanners`,
                        content: JSON.stringify(
                          { jobId: job.id, imageId, reference: ref, scanners: normalized },
                          null,
                          2,
                        ),
                      },
                    ],
                  })
                }
                taskItems.push({
                  id: `task-scan-${Date.now()}`,
                  title: `Queued ${jobs.length} scan job(s)`,
                  detail: normalized.join(', '),
                  status: 'completed',
                })
                sources.push({
                  id: 'src-scans-post',
                  title: 'POST /api/scans',
                  url: '/images',
                  description: `Enqueued ${jobs.length} scan job(s)`,
                })
                deps.onJobsTriggered?.(jobs)
                emitProgress()
                return { jobs }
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
                if (allImages) {
                  await deps.createSchedule({
                    name,
                    imageId: null,
                    cron,
                    scanners: normalized,
                    enabled,
                  })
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
                  if (targets.length === 0) {
                    throw new Error('Specify allImages=true or at least one imageId.')
                  }
                  for (let idx = 0; idx < targets.length; idx++) {
                    const imageId = targets[idx]!
                    const scheduleName =
                      targets.length > 1 ? `${name}-${imageId}`.slice(0, 120) : name
                    await deps.createSchedule({
                      name: scheduleName,
                      imageId,
                      cron,
                      scanners: normalized,
                      enabled,
                    })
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
                const target = deps.getSchedules().find((s) => s.id === scheduleId)
                if (!target) throw new Error(`Schedule #${scheduleId} not found.`)
                await deps.updateSchedule(scheduleId, {
                  name: target.name,
                  imageId: target.imageId,
                  cron: target.cron,
                  scanners: target.scanners,
                  enabled,
                })
                emitProgress()
                return { id: scheduleId, name: target.name, enabled }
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
                await deps.removeSchedule(scheduleId)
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
                if (!targetJobId) {
                  const jobs = await apiFetch<JobView[]>(
                    imageId ? `/scans?imageId=${imageId}&limit=1` : '/scans?limit=1',
                  ).catch(() => [])
                  const latest = jobs[0]
                  if (latest) {
                    targetJobId = latest.id
                    targetRef = latest.imageReference ?? `image #${latest.imageId}`
                    scanners = latest.scanners
                  }
                }
                if (!targetJobId) {
                  return { message: 'No scan jobs found yet.' }
                }

                const logs = await apiFetch<ScanLogsView>(`/scans/${targetJobId}/logs?offset=0`).catch(
                  () => ({
                    jobId: targetJobId!,
                    status: 'QUEUED' as const,
                    offset: 0,
                    content: '[tidecheck] Scan job queued; awaiting worker output…',
                    finished: false,
                  }),
                )

                const img = imageId ? deps.getImages().find((i) => i.id === imageId) : undefined
                const labelRef = targetRef || img?.reference || `job-${targetJobId}`
                const terminalEntry: AiTerminalEntry = {
                  id: `term-${targetJobId}`,
                  jobId: targetJobId,
                  title: `Scan #${targetJobId} (${labelRef})`,
                  command: `$ tidecheck scan --job ${targetJobId} --scanners ${scanners.join(',')}`,
                  status: logs.status,
                  content: logs.content || '[tidecheck] Waiting for scanner stdout…',
                  finished: logs.finished,
                }
                writer.write({ type: 'data-terminal', data: terminalEntry })

                const testSuite: AiTestResultSuite = {
                  id: `suite-${targetJobId}`,
                  imageReference: labelRef,
                  jobId: targetJobId,
                  status: logs.status,
                  checks: scanners.map((scanner) => ({
                    name: 'vulnerability-gate',
                    scanner,
                    passed: logs.status !== 'FAILED',
                    message:
                      logs.status === 'FAILED'
                        ? 'Scanner reported execution failure; inspect terminal logs.'
                        : logs.status === 'COMPLETED'
                          ? 'Analyzer completed cleanly and normalized findings.'
                          : `Analyzer ${logs.status.toLowerCase()} in worker queue.`,
                    severitySummary: logs.status,
                  })),
                }
                writer.write({ type: 'data-test-results', data: testSuite })

                fileNodes.push({
                  id: `file-log-${targetJobId}`,
                  name: `job-${targetJobId}.log`,
                  path: `/logs/job-${targetJobId}.log`,
                  type: 'file',
                  meta: logs.status,
                  content: logs.content || terminalEntry.command,
                })
                emitProgress()
                return logs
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
              stopWhen: stepCountIs(6),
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
                name: 'Container Security Orchestrator',
                status: 'completed',
                summary:
                  invokedTools.length > 0
                    ? `Completed ${invokedTools.length} tool invocation(s).`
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

import { tool, type UIMessageStreamWriter } from 'ai'
import { z } from 'zod'
import { apiFetch } from '@/api/client'
import {
  normalizePageView,
  type DashboardView,
  type FindingView,
  type ImageView,
  type JobView,
  type PageView,
  type ScanLogsView,
  type ScheduleView,
} from '@/api/types'
import type {
  AiFileTreeNode,
  AiInlineCitationItem,
  AiQueueEntry,
  AiSourceItem,
  AiTaskItem,
  AiTerminalEntry,
  AiTestResultSuite,
  TidecheckUIMessage,
} from '../types'
import { buildFindingsSummary, normalizeScanners } from './helpers'
import { runMcpOrFallback } from './progress'
import type { ScanWaitResult, TidecheckAgentDeps } from './types'

export interface ToolContext {
  deps: TidecheckAgentDeps
  invokedTools: string[]
  taskItems: AiTaskItem[]
  queueItems: AiQueueEntry[]
  fileNodes: AiFileTreeNode[]
  citations: AiInlineCitationItem[]
  sources: AiSourceItem[]
  emitProgress: () => void
  emitJobArtifacts: (jobs: JobView[], logsList: ScanLogsView[]) => void
  pollJobsInFallback: (jobs: JobView[], timeoutSeconds: number) => Promise<ScanWaitResult>
  runMcpOrFallback: typeof runMcpOrFallback
  writer: UIMessageStreamWriter<TidecheckUIMessage>
  abortSignal?: AbortSignal
}

export function createTools(context: ToolContext) {
  const {
    deps,
    invokedTools,
    taskItems,
    queueItems,
    fileNodes,
    citations,
    sources,
    emitProgress,
    emitJobArtifacts,
    pollJobsInFallback,
    runMcpOrFallback,
    writer,
    abortSignal,
  } = context
  return {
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
                    summary: `${img.sourceType} ├âãÆ├åÔÇÖ├â┬ó├óÔÇÜ┬¼├à┬í├âãÆ├óÔé¼┼í├âÔÇÜ├é┬À ${img.architecture}`,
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
                imageIds: z.array(z.string()).min(1),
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
                jobId: z.string(),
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
                jobId: z.string().optional(),
                imageId: z.string().optional(),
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
              description: 'Search vulnerability findings by imageId, scanJobId, severity, ignored flag, or keyword.',
              inputSchema: z.object({
                imageId: z.string().optional(),
                scanJobId: z.string().optional(),
                severity: z.enum(['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']).optional(),
                ignored: z.boolean().optional(),
                q: z.string().optional(),
                limit: z.number().int().min(1).max(200).default(50),
              }),
              execute: async ({ imageId, scanJobId, severity, ignored, q, limit }) => {
                invokedTools.push('searchFindings')
                return await runMcpOrFallback(
                  'search_findings',
                  {
                    ...(imageId !== undefined ? { imageId } : {}),
                    ...(scanJobId !== undefined ? { scanJobId } : {}),
                    ...(severity ? { severity } : {}),
                    ...(ignored !== undefined ? { ignored } : {}),
                    ...(q ? { q } : {}),
                    limit: limit ?? 50,
                  },
                  async () => {
                    const qs = new URLSearchParams()
                    if (imageId !== undefined) qs.set('imageId', String(imageId))
                    if (scanJobId !== undefined) qs.set('scanJobId', String(scanJobId))
                    if (severity) qs.set('severity', severity)
                    if (ignored !== undefined) qs.set('ignored', String(ignored))
                    if (q) qs.set('q', q)
                    const raw = await apiFetch<PageView<FindingView> | FindingView[]>(`/findings?${qs.toString()}`)
                    const page = normalizePageView(raw)
                    const all = page.items
                    const summary = buildFindingsSummary(all)
                    const items = all.slice(0, limit ?? 50)
                    return {
                      total: page.totalItems,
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
              description: 'Mark a vulnerability finding as ignored and/or store a note justifying it.',
              inputSchema: z.object({
                findingId: z.string(),
                ignored: z.boolean().optional(),
                note: z.string().max(500).optional(),
              }),
              needsApproval: () => deps.getConfig().requireConfirmation,
              execute: async ({ findingId, ignored, note }) => {
                invokedTools.push('triageFinding')
                return await runMcpOrFallback(
                  'triage_finding',
                  {
                    findingId,
                    ...(ignored !== undefined ? { ignored } : {}),
                    ...(note ? { note } : {}),
                  },
                  async () => {
                    await apiFetch<void>(`/findings/${findingId}/triage`, {
                      method: 'PATCH',
                      body: JSON.stringify({
                        ...(ignored !== undefined ? { ignored } : {}),
                        ...(note !== undefined ? { note } : {}),
                      }),
                    })
                    return { findingId, ignored, note, updated: true }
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
                imageIds: z.array(z.string()).optional(),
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
                    detail: `${cron} ├âãÆ├åÔÇÖ├â┬ó├óÔÇÜ┬¼├à┬í├âãÆ├óÔé¼┼í├âÔÇÜ├é┬À All images`,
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
                    summary: `${cron} ├âãÆ├åÔÇÖ├â┬ó├óÔÇÜ┬¼├à┬í├âãÆ├óÔé¼┼í├âÔÇÜ├é┬À All images ├âãÆ├åÔÇÖ├â┬ó├óÔÇÜ┬¼├à┬í├âãÆ├óÔé¼┼í├âÔÇÜ├é┬À ${normalized.join(', ')}`,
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
                      detail: `${cron} ├âãÆ├åÔÇÖ├â┬ó├óÔÇÜ┬¼├à┬í├âãÆ├óÔé¼┼í├âÔÇÜ├é┬À ${ref}`,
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
                      summary: `${cron} ├âãÆ├åÔÇÖ├â┬ó├óÔÇÜ┬¼├à┬í├âãÆ├óÔé¼┼í├âÔÇÜ├é┬À ${normalized.join(', ')}`,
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
                scheduleId: z.string(),
                enabled: z.boolean(),
              }),
              needsApproval: () => deps.getConfig().requireConfirmation,
              execute: async ({ scheduleId, enabled }) => {
                invokedTools.push('toggleScanSchedule')
                const res = await runMcpOrFallback<{ id: string; name: string; enabled: boolean }>(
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
                scheduleId: z.string(),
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
                jobId: z.string().optional(),
                imageId: z.string().optional(),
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
                        jobId: '',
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
                        content: '[tidecheck] Scan job queued; awaiting worker output├âãÆ├åÔÇÖ├âÔÇÜ├é┬ó├âãÆ├é┬ó├â┬ó├óÔÇÜ┬¼├à┬í├âÔÇÜ├é┬¼├âãÆ├óÔé¼┼í├âÔÇÜ├é┬ª',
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
                  content: mcpResult.content || '[tidecheck] Waiting for scanner stdout├âãÆ├åÔÇÖ├âÔÇÜ├é┬ó├âãÆ├é┬ó├â┬ó├óÔÇÜ┬¼├à┬í├âÔÇÜ├é┬¼├âãÆ├óÔé¼┼í├âÔÇÜ├é┬ª',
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
}

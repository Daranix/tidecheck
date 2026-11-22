import type {
  LanguageModelV4,
  LanguageModelV4CallOptions,
  LanguageModelV4GenerateResult,
  LanguageModelV4Prompt,
  LanguageModelV4StreamPart,
  LanguageModelV4StreamResult,
  LanguageModelV4Usage,
} from '@ai-sdk/provider'
import type { ImageView, ScheduleView } from '@/api/types'
import { parseNaturalLanguageIntent } from './naturalLanguageParser'
import { BUILTIN_LOCAL_MODEL_ID } from './types'

export interface LocalModelContextProvider {
  getImages: () => ImageView[]
  getSchedules: () => ScheduleView[]
  getAttachedImageIds: () => number[]
}

function emptyUsage(inputTokens = 120, outputTokens = 85, reasoningTokens = 45): LanguageModelV4Usage {
  return {
    inputTokens: {
      total: inputTokens,
      noCache: inputTokens,
      cacheRead: 0,
      cacheWrite: 0,
    },
    outputTokens: {
      total: outputTokens + reasoningTokens,
      text: outputTokens,
      reasoning: reasoningTokens,
    },
  }
}

function extractLastUserText(prompt: LanguageModelV4Prompt): string {
  for (let i = prompt.length - 1; i >= 0; i--) {
    const msg = prompt[i]
    if (msg?.role === 'user') {
      return msg.content
        .filter((part): part is { type: 'text'; text: string } => part.type === 'text')
        .map((part) => part.text)
        .join('\n')
    }
  }
  return ''
}

interface CollectedToolResult {
  toolCallId: string
  toolName: string
  output: unknown
  isError: boolean
}

function extractTurnToolResults(prompt: LanguageModelV4Prompt): CollectedToolResult[] {
  // Find index of the latest user message, then collect all tool results after it.
  let lastUserIdx = -1
  for (let i = prompt.length - 1; i >= 0; i--) {
    if (prompt[i]?.role === 'user') {
      lastUserIdx = i
      break
    }
  }
  const results: CollectedToolResult[] = []
  for (let i = Math.max(0, lastUserIdx + 1); i < prompt.length; i++) {
    const msg = prompt[i]
    if (msg?.role === 'tool') {
      for (const part of msg.content) {
        if (part.type === 'tool-result') {
          const out = part.output
          let parsed: unknown = out
          let isError = false
          if (out && typeof out === 'object' && 'type' in out && 'value' in out) {
            isError = out.type === 'error-text' || out.type === 'error-json'
            parsed = out.value
          }
          results.push({
            toolCallId: part.toolCallId,
            toolName: part.toolName,
            output: parsed,
            isError,
          })
        }
      }
    }
  }
  return results
}

function buildFinalSummary(results: CollectedToolResult[], userText: string): string {
  if (results.length === 0) {
    return [
      'I can help you **scan container images** and **create recurring cron schedules** using natural language.',
      '',
      'Try prompts like:',
      '- `"Scan nginx:latest with trivy and grype"`',
      '- `"Scan all tracked images with all scanners"`',
      '- `"Schedule a daily scan at 03:00 for alpine:3.20 with trivy"`',
      '- `"Schedule a weekly scan every Monday at 02:00"`',
    ].join('\n')
  }

  const lines: string[] = []
  for (const item of results) {
    const payload = item.output as Record<string, unknown> | null
    if (item.isError) {
      const msg = typeof payload === 'string' ? payload : JSON.stringify(payload)
      lines.push(`Tool \`${item.toolName}\` encountered an error: ${msg}`)
      continue
    }

    if (item.toolName === 'registerImage' && payload) {
      lines.push(`Registered image **${String(payload.reference ?? '')}** (\`#${String(payload.id ?? '')}\`, \`${String(payload.architecture ?? 'amd64')}\`).`)
    } else if (item.toolName === 'triggerImageScan' && payload) {
      const jobs = Array.isArray(payload.jobs) ? (payload.jobs as Array<Record<string, unknown>>) : []
      if (jobs.length > 0) {
        lines.push(`Queued **${jobs.length}** vulnerability scan job(s):`)
        for (const job of jobs) {
          const ref = String(job.imageReference ?? `image #${String(job.imageId ?? '')}`)
          const scanners = Array.isArray(job.scanners) ? job.scanners.join(', ') : ''
          lines.push(`- Job \`#${String(job.id ?? '')}\` for **${ref}** using \`${scanners}\` (${String(job.status ?? 'QUEUED')})`)
        }
      } else {
        lines.push('No scan jobs were queued because no matching target images were found.')
      }
    } else if (item.toolName === 'createScanSchedule' && payload) {
      const created = Array.isArray(payload.schedules)
        ? (payload.schedules as Array<Record<string, unknown>>)
        : [payload]
      lines.push(`Created **${created.length}** recurring scan schedule(s):`)
      for (const sched of created) {
        lines.push(
          `- **${String(sched.name ?? '')}** — cron \`${String(sched.cron ?? '')}\` (${String(sched.cronDescription ?? 'UTC')}) on \`${String(sched.imageReference ?? `image #${String(sched.imageId ?? '')}`)}\``,
        )
      }
    } else if (item.toolName === 'toggleScanSchedule' && payload) {
      lines.push(
        `Updated schedule **${String(payload.name ?? '')}** — now **${payload.enabled ? 'enabled' : 'disabled'}**.`,
      )
    } else if (item.toolName === 'deleteScanSchedule' && payload) {
      lines.push(`Deleted schedule **${String(payload.name ?? `#${String(payload.id ?? '')}`)}**.`)
    } else if (item.toolName === 'inspectScanLogs' && payload) {
      lines.push(
        `Loaded live scanner output for job \`#${String(payload.jobId ?? '')}\` (${String(payload.status ?? '')}). See the Terminal and Test Results cards below.`,
      )
    } else if (item.toolName === 'listImages' && payload) {
      const count = Array.isArray(payload.images) ? payload.images.length : 0
      lines.push(`Found **${count}** tracked container image(s) in TIDECHECK.`)
    } else if (item.toolName === 'listSchedules' && payload) {
      const count = Array.isArray(payload.schedules) ? payload.schedules.length : 0
      lines.push(`Found **${count}** configured scan schedule(s).`)
    }
  }

  if (lines.length === 0) {
    lines.push(`Processed request: "${userText}"`)
  }
  return lines.join('\n')
}

export function createLocalTidecheckModel(context: LocalModelContextProvider): LanguageModelV4 {
  let callCounter = 0

  function planStep(prompt: LanguageModelV4Prompt): {
    reasoning: string
    toolCalls: Array<{ toolCallId: string; toolName: string; input: Record<string, unknown> }>
    finalText: string
  } {
    const userText = extractLastUserText(prompt)
    const turnToolResults = extractTurnToolResults(prompt)
    const knownImages = context.getImages()
    const knownSchedules = context.getSchedules()
    const attachedIds = context.getAttachedImageIds()

    if (turnToolResults.length > 0) {
      // Check if we just registered an image and still need to scan or schedule it.
      const lastResult = turnToolResults[turnToolResults.length - 1]
      const intent = parseNaturalLanguageIntent(userText, knownImages, knownSchedules, attachedIds)
      if (lastResult?.toolName === 'registerImage' && !lastResult.isError) {
        const reg = lastResult.output as { id?: number; reference?: string } | null
        if (reg?.id) {
          if (intent.kind === 'schedule_create') {
            return {
              reasoning: `Image ${reg.reference ?? reg.id} is now registered. Creating recurring schedule (${intent.cron}) with ${intent.scanners.join(', ')}.`,
              toolCalls: [
                {
                  toolCallId: `call_${++callCounter}`,
                  toolName: 'createScanSchedule',
                  input: {
                    name: intent.name,
                    imageIds: [reg.id],
                    cron: intent.cron,
                    cronDescription: intent.cronDescription,
                    scanners: intent.scanners,
                    enabled: intent.enabled,
                  },
                },
              ],
              finalText: '',
            }
          }
          return {
            reasoning: `Image ${reg.reference ?? reg.id} is now registered. Queueing scan with ${intent.kind === 'scan' ? intent.scanners.join(', ') : 'trivy, grype'}.`,
            toolCalls: [
              {
                toolCallId: `call_${++callCounter}`,
                toolName: 'triggerImageScan',
                input: {
                  imageIds: [reg.id],
                  scanners: intent.kind === 'scan' ? intent.scanners : ['trivy', 'grype'],
                },
              },
            ],
            finalText: '',
          }
        }
      }

      // If we just triggered a scan, automatically fetch logs for the first job to populate Terminal & Test Results.
      if (lastResult?.toolName === 'triggerImageScan' && !lastResult.isError) {
        const payload = lastResult.output as { jobs?: Array<{ id: number }> } | null
        const firstJobId = payload?.jobs?.[0]?.id
        if (firstJobId && !turnToolResults.some((r) => r.toolName === 'inspectScanLogs')) {
          return {
            reasoning: `Scan job #${firstJobId} was queued. Inspecting initial execution logs and verification status.`,
            toolCalls: [
              {
                toolCallId: `call_${++callCounter}`,
                toolName: 'inspectScanLogs',
                input: { jobId: firstJobId },
              },
            ],
            finalText: '',
          }
        }
      }

      return {
        reasoning: 'All requested operations completed. Formatting concise summary and citations for the operator.',
        toolCalls: [],
        finalText: buildFinalSummary(turnToolResults, userText),
      }
    }

    const intent = parseNaturalLanguageIntent(userText, knownImages, knownSchedules, attachedIds)

    if (intent.kind === 'scan') {
      if (intent.unregisteredRefs.length > 0 && intent.targetImages.length === 0) {
        const firstRef = intent.unregisteredRefs[0]!
        return {
          reasoning: `Detected scan request for "${firstRef}" using ${intent.scanners.join(', ')}. Registering the image reference first so a scan job can be queued.`,
          toolCalls: [
            {
              toolCallId: `call_${++callCounter}`,
              toolName: 'registerImage',
              input: { reference: firstRef, architecture: 'amd64' },
            },
          ],
          finalText: '',
        }
      }

      if (intent.targetImages.length === 0) {
        return {
          reasoning: 'No tracked images are loaded in context yet. Refreshing the tracked images inventory first.',
          toolCalls: [
            {
              toolCallId: `call_${++callCounter}`,
              toolName: 'listImages',
              input: {},
            },
          ],
          finalText: '',
        }
      }

      return {
        reasoning: `Resolved ${intent.targetImages.length} target image(s) (${intent.targetImages.map((i) => i.reference).join(', ')}) and analyzers [${intent.scanners.join(', ')}]. Dispatching scan execution.`,
        toolCalls: [
          {
            toolCallId: `call_${++callCounter}`,
            toolName: 'triggerImageScan',
            input: {
              imageIds: intent.targetImages.map((img) => img.id),
              scanners: intent.scanners,
            },
          },
        ],
        finalText: '',
      }
    }

    if (intent.kind === 'schedule_create') {
      if (intent.unregisteredRefs.length > 0 && intent.targetImages.length === 0) {
        const firstRef = intent.unregisteredRefs[0]!
        return {
          reasoning: `Parsed schedule "${intent.cronDescription}" (${intent.cron}) for "${firstRef}". Registering the image before creating the schedule.`,
          toolCalls: [
            {
              toolCallId: `call_${++callCounter}`,
              toolName: 'registerImage',
              input: { reference: firstRef, architecture: 'amd64' },
            },
          ],
          finalText: '',
        }
      }

      if (intent.targetImages.length === 0) {
        return {
          reasoning: `Parsed schedule "${intent.cronDescription}" (${intent.cron}), checking available images to attach.`,
          toolCalls: [
            {
              toolCallId: `call_${++callCounter}`,
              toolName: 'listImages',
              input: {},
            },
          ],
          finalText: '',
        }
      }

      return {
        reasoning: `Parsed natural-language cadence "${intent.cronDescription}" -> UNIX cron "${intent.cron}" for ${intent.targetImages.map((i) => i.reference).join(', ')} using [${intent.scanners.join(', ')}].`,
        toolCalls: [
          {
            toolCallId: `call_${++callCounter}`,
            toolName: 'createScanSchedule',
            input: {
              name: intent.name,
              imageIds: intent.targetImages.map((img) => img.id),
              cron: intent.cron,
              cronDescription: intent.cronDescription,
              scanners: intent.scanners,
              enabled: intent.enabled,
            },
          },
        ],
        finalText: '',
      }
    }

    if (intent.kind === 'schedule_toggle' && intent.schedule) {
      return {
        reasoning: `Toggling schedule "${intent.schedule.name}" to ${intent.enabled ? 'enabled' : 'disabled'}.`,
        toolCalls: [
          {
            toolCallId: `call_${++callCounter}`,
            toolName: 'toggleScanSchedule',
            input: {
              scheduleId: intent.schedule.id,
              enabled: intent.enabled,
            },
          },
        ],
        finalText: '',
      }
    }

    if (intent.kind === 'schedule_delete' && intent.schedule) {
      return {
        reasoning: `Preparing deletion of schedule "${intent.schedule.name}" (#${intent.schedule.id}).`,
        toolCalls: [
          {
            toolCallId: `call_${++callCounter}`,
            toolName: 'deleteScanSchedule',
            input: {
              scheduleId: intent.schedule.id,
            },
          },
        ],
        finalText: '',
      }
    }

    if (intent.kind === 'logs') {
      return {
        reasoning: 'Fetching recent scan job logs and scanner verification details.',
        toolCalls: [
          {
            toolCallId: `call_${++callCounter}`,
            toolName: 'inspectScanLogs',
            input: {
              jobId: intent.jobId ?? undefined,
              imageId: intent.targetImage?.id,
            },
          },
        ],
        finalText: '',
      }
    }

    if (intent.kind === 'status') {
      return {
        reasoning: 'Retrieving current tracked container images and configured scan schedules.',
        toolCalls: [
          {
            toolCallId: `call_${++callCounter}`,
            toolName: 'listImages',
            input: {},
          },
          {
            toolCallId: `call_${++callCounter}`,
            toolName: 'listSchedules',
            input: {},
          },
        ],
        finalText: '',
      }
    }

    return {
      reasoning: 'Interpreting user message in local natural-language assistant mode.',
      toolCalls: [],
      finalText: buildFinalSummary([], userText),
    }
  }

  return {
    specificationVersion: 'v4',
    provider: 'tidecheck-local',
    modelId: BUILTIN_LOCAL_MODEL_ID,
    supportedUrls: {},

    async doGenerate(options: LanguageModelV4CallOptions): Promise<LanguageModelV4GenerateResult> {
      const plan = planStep(options.prompt)
      const content: LanguageModelV4GenerateResult['content'] = []
      if (plan.reasoning) {
        content.push({ type: 'reasoning', text: plan.reasoning })
      }
      for (const tc of plan.toolCalls) {
        content.push({
          type: 'tool-call',
          toolCallId: tc.toolCallId,
          toolName: tc.toolName,
          input: JSON.stringify(tc.input),
        })
      }
      if (plan.finalText) {
        content.push({ type: 'text', text: plan.finalText })
      }

      return {
        content,
        finishReason:
          plan.toolCalls.length > 0
            ? { unified: 'tool-calls', raw: 'tool_calls' }
            : { unified: 'stop', raw: 'stop' },
        usage: emptyUsage(),
        warnings: [],
      }
    },

    async doStream(options: LanguageModelV4CallOptions): Promise<LanguageModelV4StreamResult> {
      const plan = planStep(options.prompt)
      const parts: LanguageModelV4StreamPart[] = [
        { type: 'stream-start', warnings: [] },
      ]

      if (plan.reasoning) {
        const reasoningId = `reason_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`
        parts.push({ type: 'reasoning-start', id: reasoningId })
        parts.push({ type: 'reasoning-delta', id: reasoningId, delta: plan.reasoning })
        parts.push({ type: 'reasoning-end', id: reasoningId })
      }

      for (const tc of plan.toolCalls) {
        parts.push({
          type: 'tool-call',
          toolCallId: tc.toolCallId,
          toolName: tc.toolName,
          input: JSON.stringify(tc.input),
        })
      }

      if (plan.finalText) {
        const textId = `text_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`
        parts.push({ type: 'text-start', id: textId })
        // Emit in small word chunks so streaming UI renders progressively.
        const tokens = plan.finalText.split(/(\s+)/)
        for (const chunk of tokens) {
          if (chunk) {
            parts.push({ type: 'text-delta', id: textId, delta: chunk })
          }
        }
        parts.push({ type: 'text-end', id: textId })
      }

      parts.push({
        type: 'finish',
        finishReason:
          plan.toolCalls.length > 0
            ? { unified: 'tool-calls', raw: 'tool_calls' }
            : { unified: 'stop', raw: 'stop' },
        usage: emptyUsage(),
      })

      const stream = new ReadableStream<LanguageModelV4StreamPart>({
        start(controller) {
          for (const part of parts) {
            controller.enqueue(part)
          }
          controller.close()
        },
      })

      return { stream }
    },
  }
}

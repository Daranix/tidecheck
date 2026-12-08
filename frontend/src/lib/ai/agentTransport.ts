import { createOpenAICompatible } from '@ai-sdk/openai-compatible'
import {
  type ChatTransport,
  convertToModelMessages,
  createUIMessageStream,
  type LanguageModel,
  stepCountIs,
  streamText,
  toUIMessageStream,
} from 'ai'
import {
  type JobView,
  type ScanLogsView,
} from '@/api/types'
import { buildSystemPrompt, extractUsageNumbers } from './agentTransport/helpers'
import { pollJobsInFallback as pollJobsInFallbackFrom, runMcpOrFallback } from './agentTransport/progress'
import { emitJobArtifacts as emitJobArtifactsTo } from './agentTransport/artifacts'
import type { TidecheckAgentDeps } from './agentTransport/types'
import { createTools } from './agentTransport/tools'
import {
  type AiChainStep,
  type AiFileTreeNode,
  type AiInlineCitationItem,
  type AiPlanStep,
  type AiQueueEntry,
  type AiRuntimeConfig,
  type AiSourceItem,
  type AiTaskItem,
  type TidecheckUIMessage,
} from './types'

export type { TidecheckAgentDeps } from './agentTransport/types'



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

          const emitJobArtifacts = (jobs: JobView[], logsList: ScanLogsView[]) =>
            emitJobArtifactsTo({ getImages: deps.getImages, writer, queueItems, citations, fileNodes, emitProgress }, jobs, logsList)

          const pollJobsInFallback = (initialJobs: JobView[], timeoutSeconds: number) =>
            pollJobsInFallbackFrom(
              { pollIntervalMs: deps.pollIntervalMs ?? 1000, signal: abortSignal, emitJobArtifacts },
              initialJobs,
              timeoutSeconds,
            )

          writer.write({ type: 'start' })
          emitProgress()

          const tools = createTools({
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
          })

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

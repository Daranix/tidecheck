import { useChat } from '@ai-sdk/vue'
import type { LanguageModel } from 'ai'
import { lastAssistantMessageIsCompleteWithApprovalResponses } from 'ai'
import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import type { ImageView, JobView } from '@/api/types'
import { createTidecheckChatTransport } from '@/lib/ai/agentTransport'
import {
  type AiAttachedImage,
  type AiRuntimeConfig,
  type AiTokenUsage,
  type ReasoningEffort,
  type TidecheckUIMessage,
} from '@/lib/ai/types'
import { useImagesStore } from './images'
import { useScansStore } from './scans'
import { useSchedulesStore } from './schedules'
import { useSettingsStore } from './settings'

const DEFAULT_CONTEXT_LIMIT = 128_000

export const useAiChatStore = defineStore('aiChat', () => {
  const imagesStore = useImagesStore()
  const scansStore = useScansStore()
  const schedulesStore = useSchedulesStore()
  const settingsStore = useSettingsStore()

  const languageModelOverride = shallowRef<LanguageModel | null>(null)
  const reasoningEffortOverride = shallowRef<ReasoningEffort | null>(null)
  const attachedImages = ref<AiAttachedImage[]>([])
  const usage = ref<AiTokenUsage>({
    inputTokens: 0,
    outputTokens: 0,
    reasoningTokens: 0,
    totalTokens: 0,
    contextLimit: DEFAULT_CONTEXT_LIMIT,
  })
  const lastError = shallowRef<string | null>(null)

  const runtimeConfig = computed<AiRuntimeConfig>(() => {
    const ai = settingsStore.data.ai
    return {
      mode: ai.mode,
      modelId: ai.modelId.trim() || 'default',
      reasoningEffort: reasoningEffortOverride.value ?? ai.reasoningEffort,
      requireConfirmation: ai.requireConfirmation,
    }
  })

  function setLanguageModelOverride(model: LanguageModel | null): void {
    languageModelOverride.value = model
  }

  function updateReasoningEffort(reasoningEffort: ReasoningEffort): void {
    reasoningEffortOverride.value = reasoningEffort
  }

  function attachImage(image: ImageView): void {
    if (attachedImages.value.some((item) => item.id === image.id)) return
    attachedImages.value = [
      ...attachedImages.value,
      { id: image.id, reference: image.reference, architecture: image.architecture },
    ]
  }

  function removeAttachment(imageId: number): void {
    attachedImages.value = attachedImages.value.filter((item) => item.id !== imageId)
  }

  const transport = createTidecheckChatTransport({
    getConfig: () => runtimeConfig.value,
    getLanguageModel: () => languageModelOverride.value,
    getAttachedImageIds: () => attachedImages.value.map((item) => item.id),
    getImages: () => imagesStore.items,
    loadImages: async () => {
      await imagesStore.load()
    },
    registerImage: (reference, architecture) => imagesStore.register(reference, architecture),
    triggerScan: (imageId, scanners) => imagesStore.triggerScan(imageId, scanners),
    getSchedules: () => schedulesStore.items,
    loadSchedules: async () => {
      await schedulesStore.load()
    },
    createSchedule: (input) => schedulesStore.create(input),
    updateSchedule: (id, input) => schedulesStore.update(id, input),
    removeSchedule: (id) => schedulesStore.remove(id),
    recordUsage: (delta) => {
      const nextInput = usage.value.inputTokens + (delta.inputTokens ?? 0)
      const nextOutput = usage.value.outputTokens + (delta.outputTokens ?? 0)
      const nextReasoning = usage.value.reasoningTokens + (delta.reasoningTokens ?? 0)
      usage.value = {
        inputTokens: nextInput,
        outputTokens: nextOutput,
        reasoningTokens: nextReasoning,
        totalTokens: nextInput + nextOutput,
        contextLimit: DEFAULT_CONTEXT_LIMIT,
      }
    },
    onJobsTriggered: (_jobs: JobView[]) => {
      void scansStore.load()
    },
  })

  const chat = useChat<TidecheckUIMessage>({
    transport,
    sendAutomaticallyWhen: lastAssistantMessageIsCompleteWithApprovalResponses,
    onError: (err) => {
      lastError.value = err.message
    },
  })

  const isStreaming = computed(
    () => chat.status.value === 'streaming' || chat.status.value === 'submitted',
  )

  const endpointHost = computed(() => {
    const host = settingsStore.data.ai.endpointHost?.trim()
    if (host) return host
    const raw = settingsStore.data.ai.endpoint.trim()
    if (!raw) return null
    try {
      return new URL(raw).host
    } catch {
      return raw
    }
  })

  async function sendPrompt(text: string): Promise<void> {
    const trimmed = text.trim()
    if (!trimmed) return
    lastError.value = null
    const attachmentsSnapshot = [...attachedImages.value]
    attachedImages.value = []

    await chat.sendMessage({
      text: trimmed,
      metadata: {
        createdAt: new Date().toISOString(),
        attachedImages: attachmentsSnapshot,
      },
    })
  }

  async function approveTool(approvalId: string): Promise<void> {
    await chat.addToolApprovalResponse({
      id: approvalId,
      approved: true,
    })
  }

  async function denyTool(approvalId: string): Promise<void> {
    await chat.addToolApprovalResponse({
      id: approvalId,
      approved: false,
      reason: 'Denied by operator',
    })
  }

  function restoreCheckpoint(messageId: string): void {
    const idx = chat.messages.value.findIndex((m) => m.id === messageId)
    if (idx === -1) return
    chat.messages.value = chat.messages.value.slice(0, idx + 1)
  }

  function resetConversation(): void {
    chat.stop()
    chat.messages.value = []
    attachedImages.value = []
    lastError.value = null
    usage.value = {
      inputTokens: 0,
      outputTokens: 0,
      reasoningTokens: 0,
      totalTokens: 0,
      contextLimit: DEFAULT_CONTEXT_LIMIT,
    }
  }

  return {
    config: runtimeConfig,
    runtimeConfig,
    attachedImages,
    usage,
    lastError,
    endpointHost,
    messages: chat.messages,
    status: chat.status,
    error: chat.error,
    isStreaming,
    updateReasoningEffort,
    setLanguageModelOverride,
    attachImage,
    removeAttachment,
    sendPrompt,
    stop: chat.stop,
    approveTool,
    denyTool,
    restoreCheckpoint,
    resetConversation,
  }
})

<script setup lang="ts">
import { Bot, Container, User } from '@lucide/vue'
import { isToolUIPart, getToolName } from 'ai'
import { computed } from 'vue'
import {
  Attachment,
  AttachmentContent,
  AttachmentDescription,
  AttachmentGroup,
  AttachmentMedia,
  AttachmentTitle,
} from '@/components/ui/attachment'
import { Bubble, BubbleContent, BubbleGroup } from '@/components/ui/bubble'
import {
  Message,
  MessageAvatar,
  MessageContent,
  MessageFooter,
  MessageHeader,
} from '@/components/ui/message'
import { useTidecheckI18n, type AppLocale } from '@/i18n'
import type {
  AiChainStep,
  AiDataParts,
  AiFileTreeNode,
  AiInlineCitationItem,
  AiPlanStep,
  AiQueueEntry,
  AiSourceItem,
  AiStackTraceInfo,
  AiSubagentReport,
  AiTaskItem,
  AiTerminalEntry,
  AiTestResultSuite,
  TidecheckUIMessage,
} from '@/lib/ai/types'
import { formatDateTime } from '@/lib/date'
import AiChainOfThought from './AiChainOfThought.vue'
import AiConfirmation, { type ConfirmationState } from './AiConfirmation.vue'
import AiFileTree from './AiFileTree.vue'
import AiInlineCitation from './AiInlineCitation.vue'
import AiPlan from './AiPlan.vue'
import AiQueue from './AiQueue.vue'
import AiReasoning from './AiReasoning.vue'
import AiSources from './AiSources.vue'
import AiStackTrace from './AiStackTrace.vue'
import AiSubagent from './AiSubagent.vue'
import AiTask from './AiTask.vue'
import AiTerminal from './AiTerminal.vue'
import AiTestResults from './AiTestResults.vue'
import AiTool from './AiTool.vue'

const { message, streaming = false } = defineProps<{
  message: TidecheckUIMessage
  streaming?: boolean
}>()

const emit = defineEmits<{
  approveTool: [approvalId: string]
  denyTool: [approvalId: string]
}>()

const { locale } = useTidecheckI18n()

const isUser = computed(() => message.role === 'user')
const align = computed<'start' | 'end'>(() => (isUser.value ? 'end' : 'start'))

const attachedImages = computed(() => message.metadata?.attachedImages ?? [])

function extractDataParts<K extends keyof AiDataParts & string>(
  key: K,
): Array<AiDataParts[K]> {
  const targetType = `data-${key}`
  const results: Array<AiDataParts[K]> = []
  for (const part of message.parts) {
    if (part.type === targetType && 'data' in part && part.data !== undefined) {
      results.push(part.data as AiDataParts[K])
    }
  }
  return results
}

const reasoningParts = computed(() =>
  message.parts.filter(
    (part): part is Extract<TidecheckUIMessage['parts'][number], { type: 'reasoning' }> =>
      part.type === 'reasoning',
  ),
)

const textParts = computed(() =>
  message.parts.filter(
    (part): part is Extract<TidecheckUIMessage['parts'][number], { type: 'text' }> =>
      part.type === 'text',
  ),
)

const toolParts = computed(() =>
  message.parts.filter((part) => isToolUIPart(part)),
)

const chainOfThoughtSteps = computed<AiChainStep[]>(() => {
  const fromParts = extractDataParts('chain-of-thought').flat()
  return fromParts.length > 0 ? fromParts : (message.metadata?.chainOfThought ?? [])
})

const planSteps = computed<AiPlanStep[]>(() => {
  const fromParts = extractDataParts('plan')
  return fromParts[fromParts.length - 1] ?? message.metadata?.plan ?? []
})

const subagentReport = computed<AiSubagentReport | null>(() => {
  const fromParts = extractDataParts('subagent')
  return fromParts[fromParts.length - 1] ?? message.metadata?.subagent ?? null
})

const taskItems = computed<AiTaskItem[]>(() => {
  const fromParts = extractDataParts('tasks')
  return fromParts[fromParts.length - 1] ?? message.metadata?.tasks ?? []
})

const queueEntries = computed<AiQueueEntry[]>(() => {
  const fromParts = extractDataParts('queue')
  return fromParts[fromParts.length - 1] ?? message.metadata?.queueEntries ?? []
})

const terminals = computed<AiTerminalEntry[]>(() => {
  const byId = new Map<string, AiTerminalEntry>()
  for (const item of message.metadata?.terminals ?? []) {
    byId.set(item.id, item)
  }
  for (const entry of extractDataParts('terminal')) {
    byId.set(entry.id, entry)
  }
  return Array.from(byId.values())
})

const testResults = computed<AiTestResultSuite[]>(() => {
  const byId = new Map<string, AiTestResultSuite>()
  for (const item of message.metadata?.testResults ?? []) {
    byId.set(item.id, item)
  }
  for (const suite of extractDataParts('test-results')) {
    byId.set(suite.id, suite)
  }
  return Array.from(byId.values())
})

const fileTreeNodes = computed<AiFileTreeNode[]>(() => {
  const fromParts = extractDataParts('file-tree')
  return fromParts[fromParts.length - 1] ?? message.metadata?.fileTree ?? []
})

const citations = computed<AiInlineCitationItem[]>(() => {
  const fromParts = extractDataParts('citations')
  return fromParts[fromParts.length - 1] ?? message.metadata?.citations ?? []
})

const sources = computed<AiSourceItem[]>(() => {
  const urlSources: AiSourceItem[] = message.parts
    .filter(
      (part): part is Extract<TidecheckUIMessage['parts'][number], { type: 'source-url' }> =>
        part.type === 'source-url',
    )
    .map((part) => ({
      id: part.sourceId,
      title: part.title ?? part.url,
      url: part.url,
    }))
  const dataSources = extractDataParts('sources').flat()
  const combined = [...urlSources, ...dataSources, ...(message.metadata?.sources ?? [])]
  const dedup = new Map<string, AiSourceItem>()
  for (const item of combined) {
    dedup.set(item.id, item)
  }
  return Array.from(dedup.values())
})

const stackTrace = computed<AiStackTraceInfo | null>(() => {
  const fromParts = extractDataParts('stack-trace')
  return fromParts[fromParts.length - 1] ?? message.metadata?.stackTrace ?? null
})

function isConfirmationPart(part: ReturnType<typeof toolParts.value.find>): boolean {
  if (!part) return false
  return (
    part.state === 'approval-requested'
    || part.state === 'approval-responded'
    || part.state === 'output-denied'
  )
}

function getApprovalId(part: NonNullable<ReturnType<typeof toolParts.value.find>>): string {
  if ('approval' in part && part.approval && typeof part.approval === 'object' && 'id' in part.approval) {
    return String(part.approval.id)
  }
  return part.toolCallId
}

function getApprovalOutcome(part: NonNullable<ReturnType<typeof toolParts.value.find>>): boolean | undefined {
  if ('approval' in part && part.approval && typeof part.approval === 'object' && 'approved' in part.approval) {
    return typeof part.approval.approved === 'boolean' ? part.approval.approved : undefined
  }
  return undefined
}
</script>

<template>
  <Message data-slot="ai-message" :align="align">
    <MessageAvatar class="size-8 border border-border">
      <User v-if="isUser" class="size-4" aria-hidden="true" />
      <Bot v-else class="size-4 text-primary" aria-hidden="true" />
    </MessageAvatar>

    <MessageContent>
      <MessageHeader class="gap-2">
        <span>{{ isUser ? 'Operator' : 'TIDECHECK AI' }}</span>
        <span v-if="!isUser && message.metadata?.modelId" class="font-mono text-[11px] opacity-75">
          {{ message.metadata.modelId }}
        </span>
      </MessageHeader>

      <AttachmentGroup v-if="attachedImages.length > 0" class="py-0">
        <Attachment v-for="img in attachedImages" :key="img.id" size="sm">
          <AttachmentMedia variant="icon">
            <Container aria-hidden="true" />
          </AttachmentMedia>
          <AttachmentContent>
            <AttachmentTitle>{{ img.reference }}</AttachmentTitle>
            <AttachmentDescription>{{ img.architecture }}</AttachmentDescription>
          </AttachmentContent>
        </Attachment>
      </AttachmentGroup>

      <BubbleGroup v-if="isUser">
        <Bubble align="end" variant="default">
          <BubbleContent>
            <p
              v-for="(part, idx) in textParts"
              :key="idx"
              class="whitespace-pre-wrap"
            >
              {{ part.text }}
            </p>
          </BubbleContent>
        </Bubble>
      </BubbleGroup>

      <div v-else class="flex min-w-0 flex-col gap-3">
        <AiReasoning
          v-for="(part, idx) in reasoningParts"
          :key="`reasoning-${idx}`"
          :text="part.text"
          :streaming="part.state === 'streaming' || (streaming && idx === reasoningParts.length - 1)"
          :duration-sec="message.metadata?.reasoningDurationSec ?? 1"
        />

        <AiChainOfThought v-if="chainOfThoughtSteps.length > 0" :steps="chainOfThoughtSteps" />

        <AiPlan v-if="planSteps.length > 0" :steps="planSteps" />

        <AiSubagent v-if="subagentReport" :subagent="subagentReport" />

        <AiTask v-if="taskItems.length > 0" :tasks="taskItems" />

        <template v-for="part in toolParts" :key="part.toolCallId">
          <AiConfirmation
            v-if="isConfirmationPart(part)"
            :approval-id="getApprovalId(part)"
            :tool-name="getToolName(part)"
            :input="part.input"
            :state="part.state as ConfirmationState"
            :approved="getApprovalOutcome(part)"
            :disabled="streaming"
            @approve="emit('approveTool', $event)"
            @deny="emit('denyTool', $event)"
          />
          <AiTool
            v-else
            :tool-name="getToolName(part)"
            :state="part.state"
            :input="part.input"
            :output="'output' in part ? part.output : undefined"
            :error-text="'errorText' in part ? part.errorText : undefined"
          />
        </template>

        <AiQueue v-if="queueEntries.length > 0" :items="queueEntries" />

        <AiTerminal v-for="term in terminals" :key="term.id" :terminal="term" />

        <AiTestResults v-for="suite in testResults" :key="suite.id" :suite="suite" />

        <AiFileTree v-if="fileTreeNodes.length > 0" :nodes="fileTreeNodes" />

        <AiStackTrace v-if="stackTrace" :stack-trace="stackTrace" />

        <BubbleGroup v-if="textParts.some((p) => p.text.trim().length > 0)">
          <Bubble align="start" variant="secondary" class="max-w-full">
            <BubbleContent class="flex flex-col gap-2">
              <div
                v-for="(part, idx) in textParts"
                :key="`text-${idx}`"
                class="whitespace-pre-wrap text-sm leading-relaxed"
              >
                {{ part.text }}
              </div>
              <div v-if="citations.length > 0" class="flex flex-wrap items-center gap-1.5 pt-1">
                <AiInlineCitation
                  v-for="citation in citations"
                  :key="citation.id"
                  :citation="citation"
                />
              </div>
            </BubbleContent>
          </Bubble>
        </BubbleGroup>

        <AiSources v-if="sources.length > 0" :sources="sources" />
      </div>

      <MessageFooter v-if="message.metadata?.createdAt">
        <span>{{ formatDateTime(message.metadata.createdAt, locale as AppLocale) }}</span>
      </MessageFooter>
    </MessageContent>
  </Message>
</template>

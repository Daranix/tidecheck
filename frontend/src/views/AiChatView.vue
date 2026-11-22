<script setup lang="ts">
import { BotMessageSquare, RotateCcw, Settings2 } from '@lucide/vue'
import { computed, onMounted, shallowRef } from 'vue'
import { RouterLink } from 'vue-router'
import { toast } from 'vue-sonner'
import {
  AiChat,
  AiCheckpoint,
  AiContext,
  AiMessage,
  AiPromptInput,
  AiSuggestion,
} from '@/components/ai-elements'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Empty,
  EmptyContent,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { useTidecheckI18n } from '@/i18n'
import { useAiChatStore } from '@/stores/aiChat'
import { useImagesStore } from '@/stores/images'
import { useSchedulesStore } from '@/stores/schedules'
import { useSettingsStore } from '@/stores/settings'

const aiChat = useAiChatStore()
const imagesStore = useImagesStore()
const schedulesStore = useSchedulesStore()
const settings = useSettingsStore()
const { t } = useTidecheckI18n()

const promptDraft = shallowRef('')

onMounted(() => {
  void settings.ensureLoaded()
  void imagesStore.load()
  void schedulesStore.load()
})

const messageIds = computed(() => aiChat.messages.map((m) => m.id))

const endpointBadgeLabel = computed(() => {
  if (aiChat.config.mode === 'openai-compatible') {
    if (aiChat.endpointHost) {
      return t('aiChat.customEndpointBadge', { host: aiChat.endpointHost })
    }
    return t('aiChat.modelBadge', { model: aiChat.config.modelId })
  }
  return t('aiChat.localAgentBadge')
})

async function handleSubmitPrompt(text: string): Promise<void> {
  if (!settings.aiChatAvailable) return
  promptDraft.value = ''
  await aiChat.sendPrompt(text)
}

async function handleSuggestionSelect(prompt: string): Promise<void> {
  if (!settings.aiChatAvailable) return
  promptDraft.value = ''
  await aiChat.sendPrompt(prompt)
}

function handleRestoreCheckpoint(messageId: string): void {
  aiChat.restoreCheckpoint(messageId)
  toast.success(t('aiChat.checkpointRestored'))
}
</script>

<template>
  <div class="mx-auto flex h-[calc(100dvh-3.5rem)] w-full max-w-7xl flex-col gap-4 px-4 py-5 sm:px-6 lg:h-dvh">
    <div v-if="!settings.aiChatAvailable" class="flex flex-1 items-center justify-center">
      <Empty class="max-w-lg border border-dashed border-border bg-card">
        <EmptyHeader>
          <EmptyMedia variant="icon">
            <BotMessageSquare aria-hidden="true" />
          </EmptyMedia>
          <EmptyTitle>{{ t('aiChat.providerNotConfigured') }}</EmptyTitle>
          <EmptyDescription>{{ t('aiChat.providerNotConfiguredDescription') }}</EmptyDescription>
        </EmptyHeader>
        <EmptyContent>
          <Button as-child variant="outline">
            <RouterLink to="/settings">
              <Settings2 data-icon="inline-start" aria-hidden="true" />
              {{ t('aiChat.openSettings') }}
            </RouterLink>
          </Button>
        </EmptyContent>
      </Empty>
    </div>

    <AiChat v-else :message-ids="messageIds">
      <template #header>
        <div class="flex min-w-0 flex-col gap-0.5">
          <div class="flex flex-wrap items-center gap-2">
            <h1 class="text-base font-semibold tracking-tight text-foreground">
              {{ t('aiChat.title') }}
            </h1>
            <Badge variant="outline" class="font-mono text-xs">
              {{ endpointBadgeLabel }}
            </Badge>
            <Badge
              v-if="aiChat.config.mode === 'openai-compatible' && aiChat.config.modelId"
              variant="secondary"
              class="font-mono text-xs"
            >
              {{ aiChat.config.modelId }}
            </Badge>
          </div>
          <p class="truncate text-xs text-muted-foreground">
            {{ t('aiChat.managedByAdmin') }}
          </p>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <AiContext :usage="aiChat.usage" />
          <Button
            type="button"
            variant="ghost"
            size="sm"
            :disabled="aiChat.messages.length === 0"
            @click="aiChat.resetConversation()"
          >
            <RotateCcw data-icon="inline-start" aria-hidden="true" />
            {{ t('aiChat.newChat') }}
          </Button>
        </div>
      </template>

      <template #empty>
        <Empty class="my-auto border border-dashed border-border bg-background/50">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <BotMessageSquare aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('aiChat.welcomeTitle') }}</EmptyTitle>
            <EmptyDescription>{{ t('aiChat.welcomeSubtitle') }}</EmptyDescription>
          </EmptyHeader>
        </Empty>
      </template>

      <template #message="{ id, index }">
        <div v-if="aiChat.messages[index]" class="flex flex-col gap-3">
          <AiMessage
            :message="aiChat.messages[index]!"
            :streaming="aiChat.isStreaming && index === aiChat.messages.length - 1"
            @approve-tool="aiChat.approveTool"
            @deny-tool="aiChat.denyTool"
          />
          <AiCheckpoint
            v-if="
              aiChat.messages[index]!.role === 'assistant'
                && (!aiChat.isStreaming || index < aiChat.messages.length - 1)
            "
            :checkpoint-id="id"
            :can-restore="index < aiChat.messages.length - 1"
            @restore="handleRestoreCheckpoint"
          />
        </div>
      </template>

      <template #suggestions>
        <div class="flex flex-col gap-1.5">
          <Alert v-if="aiChat.lastError" variant="destructive">
            <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
            <AlertDescription>{{ aiChat.lastError }}</AlertDescription>
          </Alert>
          <AiSuggestion :disabled="aiChat.isStreaming" @select="handleSuggestionSelect" />
        </div>
      </template>

      <template #composer>
        <AiPromptInput
          v-model="promptDraft"
          :images="imagesStore.items"
          :attached-images="aiChat.attachedImages"
          :reasoning-effort="aiChat.config.reasoningEffort"
          :streaming="aiChat.isStreaming"
          @submit="handleSubmitPrompt"
          @stop="aiChat.stop()"
          @attach-image="aiChat.attachImage"
          @remove-attachment="aiChat.removeAttachment"
          @update:reasoning-effort="aiChat.updateReasoningEffort"
        />
      </template>
    </AiChat>
  </div>
</template>

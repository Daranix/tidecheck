<script setup lang="ts">
import { ArrowUp, Container, Paperclip, Settings2, Square, X } from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import type { ImageView } from '@/api/types'
import {
  Attachment,
  AttachmentAction,
  AttachmentActions,
  AttachmentContent,
  AttachmentDescription,
  AttachmentGroup,
  AttachmentMedia,
  AttachmentTitle,
} from '@/components/ui/attachment'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import {
  InputGroup,
  InputGroupAddon,
  InputGroupButton,
  InputGroupTextarea,
} from '@/components/ui/input-group'
import { useTidecheckI18n } from '@/i18n'
import type { AiAttachedImage, ReasoningEffort } from '@/lib/ai/types'
import AiModelSelector from './AiModelSelector.vue'

const promptText = defineModel<string>('modelValue', { default: '' })

const {
  images = [],
  attachedImages = [],
  modelId,
  reasoningEffort,
  customModelId = '',
  streaming = false,
} = defineProps<{
  images?: ImageView[]
  attachedImages?: AiAttachedImage[]
  modelId: string
  reasoningEffort: ReasoningEffort
  customModelId?: string
  streaming?: boolean
}>()

const emit = defineEmits<{
  submit: [text: string]
  stop: []
  attachImage: [image: ImageView]
  removeAttachment: [imageId: number]
  openSettings: []
  'update:modelId': [modelId: string]
  'update:reasoningEffort': [effort: ReasoningEffort]
}>()

const { t } = useTidecheckI18n()
const lastCompositionEndAt = shallowRef<number | null>(null)

const canSubmit = computed(() => promptText.value.trim().length > 0 && !streaming)

function submitPrompt(): void {
  const trimmed = promptText.value.trim()
  if (!trimmed || streaming) return
  emit('submit', trimmed)
}

function handleCompositionEnd(event: CompositionEvent): void {
  lastCompositionEndAt.value = event.timeStamp
}

function handleKeyDown(event: KeyboardEvent): void {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()

    // IME safety per modern-web-guidance: ignore Enter confirming composition (including WebKit order bug).
    if (event.isComposing || event.keyCode === 229) {
      return
    }
    if (
      lastCompositionEndAt.value !== null
      && Math.abs(event.timeStamp - lastCompositionEndAt.value) < 50
    ) {
      return
    }

    submitPrompt()
  }
}
</script>

<template>
  <form data-slot="ai-prompt-input" class="w-full" @submit.prevent="submitPrompt">
    <label for="ai-chat-prompt-textarea" class="sr-only">
      {{ t('aiChat.promptPlaceholder') }}
    </label>
    <InputGroup class="flex-col items-stretch bg-card">
      <InputGroupAddon
        v-if="attachedImages.length > 0"
        align="block-start"
        class="border-b border-border/60 pb-2"
      >
        <AttachmentGroup class="w-full py-0">
          <Attachment v-for="item in attachedImages" :key="item.id" size="sm">
            <AttachmentMedia variant="icon">
              <Container aria-hidden="true" />
            </AttachmentMedia>
            <AttachmentContent>
              <AttachmentTitle>{{ item.reference }}</AttachmentTitle>
              <AttachmentDescription>{{ item.architecture }}</AttachmentDescription>
            </AttachmentContent>
            <AttachmentActions>
              <AttachmentAction
                type="button"
                :aria-label="t('common.remove')"
                @click="emit('removeAttachment', item.id)"
              >
                <X aria-hidden="true" />
              </AttachmentAction>
            </AttachmentActions>
          </Attachment>
        </AttachmentGroup>
      </InputGroupAddon>

      <InputGroupTextarea
        id="ai-chat-prompt-textarea"
        v-model="promptText"
        rows="2"
        class="min-h-16 px-3.5 py-2.5 text-sm"
        :placeholder="t('aiChat.promptPlaceholder')"
        :disabled="streaming"
        @compositionend="handleCompositionEnd"
        @keydown="handleKeyDown"
      />

      <InputGroupAddon align="block-end" class="justify-between border-t border-border/60 pt-2">
        <div class="flex flex-wrap items-center gap-1">
          <DropdownMenu>
            <DropdownMenuTrigger as-child>
              <InputGroupButton
                type="button"
                variant="ghost"
                size="xs"
                :disabled="streaming"
                :aria-label="t('aiChat.attachImage')"
              >
                <Paperclip aria-hidden="true" />
                <span class="hidden sm:inline">{{ t('aiChat.attachImage') }}</span>
              </InputGroupButton>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="start" class="w-64">
              <DropdownMenuGroup>
                <DropdownMenuLabel>{{ t('aiChat.attachImage') }}</DropdownMenuLabel>
                <DropdownMenuSeparator />
                <DropdownMenuItem v-if="images.length === 0" disabled>
                  {{ t('aiChat.noImagesAttached') }}
                </DropdownMenuItem>
                <DropdownMenuItem
                  v-for="image in images"
                  :key="image.id"
                  @select="emit('attachImage', image)"
                >
                  <Container class="size-3.5 text-muted-foreground" aria-hidden="true" />
                  <span class="truncate font-mono text-xs">{{ image.reference }}</span>
                </DropdownMenuItem>
              </DropdownMenuGroup>
            </DropdownMenuContent>
          </DropdownMenu>

          <AiModelSelector
            :model-id="modelId"
            :reasoning-effort="reasoningEffort"
            :custom-model-id="customModelId"
            :disabled="streaming"
            @update:model-id="emit('update:modelId', $event)"
            @update:reasoning-effort="emit('update:reasoningEffort', $event)"
          />
        </div>

        <div class="flex items-center gap-1.5">
          <InputGroupButton
            type="button"
            variant="ghost"
            size="icon-xs"
            :aria-label="t('aiChat.configureEndpoint')"
            @click="emit('openSettings')"
          >
            <Settings2 aria-hidden="true" />
          </InputGroupButton>

          <InputGroupButton
            v-if="streaming"
            type="button"
            variant="destructive"
            size="sm"
            :aria-label="t('aiChat.stop')"
            @click="emit('stop')"
          >
            <Square aria-hidden="true" />
            <span>{{ t('aiChat.stop') }}</span>
          </InputGroupButton>
          <InputGroupButton
            v-else
            type="submit"
            variant="default"
            size="sm"
            :disabled="!canSubmit"
            :aria-label="t('aiChat.send')"
          >
            <ArrowUp aria-hidden="true" />
            <span>{{ t('aiChat.send') }}</span>
          </InputGroupButton>
        </div>
      </InputGroupAddon>
    </InputGroup>
  </form>
</template>

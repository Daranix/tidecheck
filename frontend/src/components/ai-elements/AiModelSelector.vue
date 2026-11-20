<script setup lang="ts">
import { Brain, Check, ChevronDown, Cpu } from '@lucide/vue'
import { computed } from 'vue'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { InputGroupButton } from '@/components/ui/input-group'
import { useTidecheckI18n } from '@/i18n'
import { DEFAULT_MODEL_OPTIONS, type AiModelOption, type ReasoningEffort } from '@/lib/ai/types'

const {
  modelId,
  reasoningEffort,
  customModelId = '',
  disabled = false,
} = defineProps<{
  modelId: string
  reasoningEffort: ReasoningEffort
  customModelId?: string
  disabled?: boolean
}>()

const emit = defineEmits<{
  'update:modelId': [modelId: string]
  'update:reasoningEffort': [effort: ReasoningEffort]
}>()

const { t } = useTidecheckI18n()

const modelOptions = computed<AiModelOption[]>(() => {
  const trimmed = customModelId.trim()
  if (trimmed && !DEFAULT_MODEL_OPTIONS.some((option) => option.id === trimmed)) {
    return [
      { id: trimmed, label: trimmed, provider: 'Custom endpoint' },
      ...DEFAULT_MODEL_OPTIONS,
    ]
  }
  return DEFAULT_MODEL_OPTIONS
})

const activeModelLabel = computed(() => {
  return modelOptions.value.find((m) => m.id === modelId)?.label ?? modelId
})

const effortOptions = computed<Array<{ value: ReasoningEffort; label: string }>>(() => [
  { value: 'low', label: t('aiChat.effortLow') },
  { value: 'medium', label: t('aiChat.effortMedium') },
  { value: 'high', label: t('aiChat.effortHigh') },
])

const activeEffortLabel = computed(() => {
  return effortOptions.value.find((e) => e.value === reasoningEffort)?.label ?? reasoningEffort
})
</script>

<template>
  <div data-slot="ai-model-selector" class="flex flex-wrap items-center gap-1">
    <DropdownMenu>
      <DropdownMenuTrigger as-child>
        <InputGroupButton
          type="button"
          variant="ghost"
          size="xs"
          :disabled="disabled"
          :aria-label="t('aiChat.modelSelectorLabel')"
          class="font-mono text-xs text-muted-foreground hover:text-foreground"
        >
          <Cpu aria-hidden="true" />
          <span class="max-w-36 truncate">{{ activeModelLabel }}</span>
          <ChevronDown aria-hidden="true" />
        </InputGroupButton>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" class="w-64">
        <DropdownMenuGroup>
          <DropdownMenuLabel>{{ t('aiChat.modelSelectorLabel') }}</DropdownMenuLabel>
          <DropdownMenuSeparator />
          <DropdownMenuItem
            v-for="option in modelOptions"
            :key="option.id"
            class="justify-between"
            @select="emit('update:modelId', option.id)"
          >
            <div class="flex min-w-0 flex-col">
              <span class="truncate font-mono text-xs font-medium">{{ option.label }}</span>
              <span class="truncate text-[11px] text-muted-foreground">{{ option.provider }}</span>
            </div>
            <Check v-if="option.id === modelId" class="size-3.5 shrink-0 text-primary" aria-hidden="true" />
          </DropdownMenuItem>
        </DropdownMenuGroup>
      </DropdownMenuContent>
    </DropdownMenu>

    <DropdownMenu>
      <DropdownMenuTrigger as-child>
        <InputGroupButton
          type="button"
          variant="ghost"
          size="xs"
          :disabled="disabled"
          :aria-label="t('aiChat.reasoningEffortLabel')"
          class="font-mono text-xs text-muted-foreground hover:text-foreground"
        >
          <Brain aria-hidden="true" />
          <span>{{ activeEffortLabel }}</span>
          <ChevronDown aria-hidden="true" />
        </InputGroupButton>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" class="w-44">
        <DropdownMenuGroup>
          <DropdownMenuLabel>{{ t('aiChat.reasoningEffortLabel') }}</DropdownMenuLabel>
          <DropdownMenuSeparator />
          <DropdownMenuItem
            v-for="effort in effortOptions"
            :key="effort.value"
            class="justify-between"
            @select="emit('update:reasoningEffort', effort.value)"
          >
            <span>{{ effort.label }}</span>
            <Check
              v-if="effort.value === reasoningEffort"
              class="size-3.5 shrink-0 text-primary"
              aria-hidden="true"
            />
          </DropdownMenuItem>
        </DropdownMenuGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  </div>
</template>

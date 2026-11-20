<script setup lang="ts">
import { Sparkles } from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import { Spinner } from '@/components/ui/spinner'
import {
  Trace,
  TraceCollapsible,
  TraceCollapsibleContent,
  TraceCollapsibleTrigger,
  TraceIcon,
  TraceLine,
  TraceTitle,
} from '@/components/ui/trace'
import { useTidecheckI18n } from '@/i18n'

const {
  text,
  streaming = false,
  durationSec = 1,
} = defineProps<{
  text: string
  streaming?: boolean
  durationSec?: number
}>()

const { t } = useTidecheckI18n()
const open = shallowRef(false)

const headerText = computed(() =>
  streaming
    ? t('aiChat.reasoningThinking')
    : t('aiChat.reasoningThoughtFor', { seconds: Math.max(1, durationSec) }),
)
</script>

<template>
  <Trace v-if="text.trim().length > 0" data-slot="ai-reasoning">
    <TraceCollapsible v-model:open="open">
      <TraceCollapsibleTrigger>
        <TraceLine :status="streaming ? 'running' : undefined">
          <TraceIcon>
            <Spinner v-if="streaming" class="size-3.5" />
            <Sparkles v-else />
          </TraceIcon>
          <TraceTitle>{{ headerText }}</TraceTitle>
        </TraceLine>
      </TraceCollapsibleTrigger>
      <TraceCollapsibleContent>
        <p class="whitespace-pre-wrap text-xs leading-relaxed text-muted-foreground">
          {{ text }}
        </p>
      </TraceCollapsibleContent>
    </TraceCollapsible>
  </Trace>
</template>

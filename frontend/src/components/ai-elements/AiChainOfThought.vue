<script setup lang="ts">
import { BrainCircuit, CheckCircle2, CircleAlert, CircleDot } from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import { Badge } from '@/components/ui/badge'
import { Spinner } from '@/components/ui/spinner'
import {
  Trace,
  TraceCollapsible,
  TraceCollapsibleContent,
  TraceCollapsibleTrigger,
  TraceDescription,
  TraceIcon,
  TraceLine,
  TraceTitle,
} from '@/components/ui/trace'
import { useTidecheckI18n } from '@/i18n'
import type { AiChainStep } from '@/lib/ai/types'

const { steps, defaultOpen = false } = defineProps<{
  steps: AiChainStep[]
  defaultOpen?: boolean
}>()

const { t } = useTidecheckI18n()
const open = shallowRef(defaultOpen)

const hasRunning = computed(() => steps.some((step) => step.status === 'running'))
const hasError = computed(() => steps.some((step) => step.status === 'error'))
const traceStatus = computed<'running' | 'error' | undefined>(() => {
  if (hasError.value) return 'error'
  if (hasRunning.value) return 'running'
  return undefined
})
</script>

<template>
  <Trace v-if="steps.length > 0" data-slot="ai-chain-of-thought">
    <TraceCollapsible v-model:open="open">
      <TraceCollapsibleTrigger>
        <TraceLine :status="traceStatus">
          <TraceIcon>
            <Spinner v-if="hasRunning" class="size-3.5" />
            <BrainCircuit v-else />
          </TraceIcon>
          <TraceTitle>{{ t('aiChat.chainOfThought') }}</TraceTitle>
          <TraceDescription>
            <Badge variant="secondary" class="font-mono text-xs">
              {{ t('aiChat.stepsCount', { count: steps.length }) }}
            </Badge>
          </TraceDescription>
        </TraceLine>
      </TraceCollapsibleTrigger>

      <TraceCollapsibleContent>
        <div class="flex flex-col gap-2">
          <div v-for="step in steps" :key="step.id" class="flex flex-col gap-0.5">
            <TraceLine :status="step.status === 'completed' ? undefined : step.status">
              <TraceIcon>
                <Spinner v-if="step.status === 'running'" class="size-3.5" />
                <CircleAlert v-else-if="step.status === 'error'" />
                <CheckCircle2 v-else-if="step.status === 'completed'" class="text-primary" />
                <CircleDot v-else />
              </TraceIcon>
              <TraceTitle>{{ step.label }}</TraceTitle>
              <TraceDescription v-if="step.durationMs !== undefined">
                {{ step.durationMs }}ms
              </TraceDescription>
            </TraceLine>
            <p v-if="step.detail" class="pl-6 text-xs text-muted-foreground">
              {{ step.detail }}
            </p>
          </div>
        </div>
      </TraceCollapsibleContent>
    </TraceCollapsible>
  </Trace>
</template>

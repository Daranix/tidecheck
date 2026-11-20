<script setup lang="ts">
import { CheckCircle2, CircleAlert, CircleDot, ListChecks } from '@lucide/vue'
import { computed } from 'vue'
import { Badge } from '@/components/ui/badge'
import { Bubble, BubbleContent } from '@/components/ui/bubble'
import { Spinner } from '@/components/ui/spinner'
import {
  Trace,
  TraceDescription,
  TraceIcon,
  TraceLine,
  TraceTitle,
} from '@/components/ui/trace'
import { useTidecheckI18n } from '@/i18n'
import type { AiPlanStep } from '@/lib/ai/types'

const { steps } = defineProps<{
  steps: AiPlanStep[]
}>()

const { t } = useTidecheckI18n()

const completedCount = computed(() => steps.filter((s) => s.status === 'completed').length)
</script>

<template>
  <Bubble v-if="steps.length > 0" data-slot="ai-plan" variant="outline" class="w-full max-w-full">
    <BubbleContent class="w-full p-3">
      <div class="flex flex-col gap-2.5">
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-2 text-xs font-medium text-foreground">
            <ListChecks class="size-4 text-primary" aria-hidden="true" />
            <span>{{ t('aiChat.planTitle') }}</span>
          </div>
          <Badge variant="secondary" class="font-mono text-xs tabular-nums">
            {{ completedCount }}/{{ steps.length }}
          </Badge>
        </div>

        <Trace>
          <div v-for="step in steps" :key="step.id" class="flex flex-col gap-0.5">
            <TraceLine :status="step.status === 'completed' ? undefined : step.status">
              <TraceIcon>
                <Spinner v-if="step.status === 'running'" class="size-3.5" />
                <CircleAlert v-else-if="step.status === 'error'" />
                <CheckCircle2 v-else-if="step.status === 'completed'" class="text-primary" />
                <CircleDot v-else />
              </TraceIcon>
              <TraceTitle>{{ step.title }}</TraceTitle>
            </TraceLine>
            <TraceDescription v-if="step.description" class="pl-6 text-xs">
              {{ step.description }}
            </TraceDescription>
          </div>
        </Trace>
      </div>
    </BubbleContent>
  </Bubble>
</template>

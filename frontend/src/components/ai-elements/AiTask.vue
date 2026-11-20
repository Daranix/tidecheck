<script setup lang="ts">
import { CheckCircle2, CircleAlert, CircleDot, ClipboardList } from '@lucide/vue'
import { Spinner } from '@/components/ui/spinner'
import {
  Trace,
  TraceDescription,
  TraceIcon,
  TraceLine,
  TraceTitle,
} from '@/components/ui/trace'
import { useTidecheckI18n } from '@/i18n'
import type { AiTaskItem } from '@/lib/ai/types'

const { tasks } = defineProps<{
  tasks: AiTaskItem[]
}>()

const { t } = useTidecheckI18n()
</script>

<template>
  <div v-if="tasks.length > 0" data-slot="ai-task" class="flex flex-col gap-1.5 border border-border bg-background/60 p-3">
    <div class="flex items-center gap-2 text-xs font-medium text-foreground">
      <ClipboardList class="size-3.5 text-primary" aria-hidden="true" />
      <span>{{ t('aiChat.taskTitle') }}</span>
    </div>

    <Trace>
      <div v-for="task in tasks" :key="task.id" class="flex flex-col gap-0.5">
        <TraceLine :status="task.status === 'completed' ? undefined : task.status">
          <TraceIcon>
            <Spinner v-if="task.status === 'running'" class="size-3.5" />
            <CircleAlert v-else-if="task.status === 'error'" />
            <CheckCircle2 v-else-if="task.status === 'completed'" class="text-primary" />
            <CircleDot v-else />
          </TraceIcon>
          <TraceTitle>{{ task.title }}</TraceTitle>
          <TraceDescription v-if="task.duration">{{ task.duration }}</TraceDescription>
        </TraceLine>
        <p v-if="task.detail" class="pl-6 text-xs text-muted-foreground">
          {{ task.detail }}
        </p>
      </div>
    </Trace>
  </div>
</template>

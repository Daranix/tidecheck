<script setup lang="ts">
import { Bot, CheckCircle2, CircleAlert } from '@lucide/vue'
import { shallowRef } from 'vue'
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
import type { AiSubagentReport } from '@/lib/ai/types'

const { subagent } = defineProps<{
  subagent: AiSubagentReport
}>()

const { t } = useTidecheckI18n()
const open = shallowRef(false)
</script>

<template>
  <Trace data-slot="ai-subagent">
    <TraceCollapsible v-model:open="open">
      <TraceCollapsibleTrigger>
        <TraceLine :status="subagent.status === 'completed' ? undefined : subagent.status">
          <TraceIcon>
            <Spinner v-if="subagent.status === 'running'" class="size-3.5" />
            <CircleAlert v-else-if="subagent.status === 'error'" />
            <Bot v-else />
          </TraceIcon>
          <TraceTitle>{{ t('aiChat.subagentTitle') }}: {{ subagent.name }}</TraceTitle>
          <TraceDescription>
            <Badge variant="outline" class="font-mono text-xs">
              {{ subagent.tools.length }}
            </Badge>
          </TraceDescription>
        </TraceLine>
      </TraceCollapsibleTrigger>

      <TraceCollapsibleContent>
        <div class="flex flex-col gap-2 text-xs">
          <p class="text-muted-foreground">{{ subagent.summary }}</p>
          <div v-if="subagent.tools.length > 0" class="flex flex-wrap gap-1.5">
            <Badge
              v-for="toolName in subagent.tools"
              :key="toolName"
              variant="secondary"
              class="gap-1 font-mono text-[11px]"
            >
              <CheckCircle2 class="size-3 text-primary" aria-hidden="true" />
              <span>{{ toolName }}</span>
            </Badge>
          </div>
        </div>
      </TraceCollapsibleContent>
    </TraceCollapsible>
  </Trace>
</template>

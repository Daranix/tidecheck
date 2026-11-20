<script setup lang="ts">
import { Gauge } from '@lucide/vue'
import { computed } from 'vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { HoverCard, HoverCardContent, HoverCardTrigger } from '@/components/ui/hover-card'
import { Progress } from '@/components/ui/progress'
import { useTidecheckI18n } from '@/i18n'
import type { AiTokenUsage } from '@/lib/ai/types'

const { usage } = defineProps<{
  usage: AiTokenUsage
}>()

const { t, n } = useTidecheckI18n()

const percentage = computed(() => {
  if (!usage.contextLimit) return 0
  return Math.min(100, Math.round((usage.totalTokens / usage.contextLimit) * 100))
})
</script>

<template>
  <HoverCard>
    <HoverCardTrigger as-child>
      <Button data-slot="ai-context" type="button" variant="outline" size="sm" class="gap-2 font-mono text-xs tabular-nums">
        <Gauge data-icon="inline-start" aria-hidden="true" />
        <span>{{ t('aiChat.contextLabel') }}</span>
        <Badge variant="secondary" class="font-mono text-xs">
          {{ percentage }}%
        </Badge>
      </Button>
    </HoverCardTrigger>
    <HoverCardContent class="w-72 p-4" align="end">
      <div class="flex flex-col gap-3">
        <div class="flex items-center justify-between gap-2">
          <span class="text-xs font-medium text-foreground">
            {{ t('aiChat.contextWindow') }}
          </span>
          <span class="font-mono text-xs text-muted-foreground tabular-nums">
            {{ n(usage.totalTokens, 'integer') }} / {{ n(usage.contextLimit, 'integer') }}
          </span>
        </div>
        <Progress :model-value="percentage" />
        <dl class="flex flex-col gap-1.5 text-xs">
          <div class="flex items-center justify-between">
            <dt class="text-muted-foreground">{{ t('aiChat.inputTokens') }}</dt>
            <dd class="font-mono text-foreground tabular-nums">{{ n(usage.inputTokens, 'integer') }}</dd>
          </div>
          <div class="flex items-center justify-between">
            <dt class="text-muted-foreground">{{ t('aiChat.outputTokens') }}</dt>
            <dd class="font-mono text-foreground tabular-nums">{{ n(usage.outputTokens, 'integer') }}</dd>
          </div>
          <div class="flex items-center justify-between">
            <dt class="text-muted-foreground">{{ t('aiChat.reasoningTokens') }}</dt>
            <dd class="font-mono text-foreground tabular-nums">{{ n(usage.reasoningTokens, 'integer') }}</dd>
          </div>
          <div class="flex items-center justify-between border-t border-border pt-1.5 font-medium">
            <dt class="text-foreground">{{ t('aiChat.totalTokens') }}</dt>
            <dd class="font-mono text-foreground tabular-nums">{{ n(usage.totalTokens, 'integer') }}</dd>
          </div>
        </dl>
      </div>
    </HoverCardContent>
  </HoverCard>
</template>

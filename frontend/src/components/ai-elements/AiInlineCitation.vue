<script setup lang="ts">
import { ExternalLink, Quote } from '@lucide/vue'
import { RouterLink } from 'vue-router'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { HoverCard, HoverCardContent, HoverCardTrigger } from '@/components/ui/hover-card'
import { useTidecheckI18n } from '@/i18n'
import type { AiInlineCitationItem } from '@/lib/ai/types'

const { citation } = defineProps<{
  citation: AiInlineCitationItem
}>()

const { t } = useTidecheckI18n()
</script>

<template>
  <HoverCard>
    <HoverCardTrigger as-child>
      <Button
        data-slot="ai-inline-citation"
        type="button"
        variant="secondary"
        size="xs"
        class="h-5 gap-1 px-1.5 font-mono text-[11px]"
      >
        <Quote class="size-3" aria-hidden="true" />
        <span class="truncate">{{ citation.label }}</span>
      </Button>
    </HoverCardTrigger>
    <HoverCardContent class="w-72 p-3">
      <div class="flex flex-col gap-2">
        <div class="flex items-center justify-between gap-2">
          <span class="truncate font-mono text-xs font-semibold text-foreground">
            {{ citation.label }}
          </span>
          <Badge v-if="citation.status" variant="outline" class="font-mono text-[10px]">
            {{ citation.status }}
          </Badge>
        </div>
        <p class="text-xs leading-relaxed text-muted-foreground">
          {{ citation.summary }}
        </p>
        <RouterLink
          :to="citation.to"
          class="inline-flex items-center gap-1 text-xs font-medium text-primary hover:underline"
        >
          <span>{{ t('aiChat.citationOpen') }}</span>
          <ExternalLink class="size-3" aria-hidden="true" />
        </RouterLink>
      </div>
    </HoverCardContent>
  </HoverCard>
</template>

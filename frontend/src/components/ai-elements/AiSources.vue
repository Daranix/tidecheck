<script setup lang="ts">
import { BookOpen, ExternalLink } from '@lucide/vue'
import { shallowRef } from 'vue'
import { RouterLink } from 'vue-router'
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
import type { AiSourceItem } from '@/lib/ai/types'

const { sources } = defineProps<{
  sources: AiSourceItem[]
}>()

const { t } = useTidecheckI18n()
const open = shallowRef(false)
</script>

<template>
  <Trace v-if="sources.length > 0" data-slot="ai-sources">
    <TraceCollapsible v-model:open="open">
      <TraceCollapsibleTrigger>
        <TraceLine>
          <TraceIcon>
            <BookOpen />
          </TraceIcon>
          <TraceTitle>{{ t('aiChat.sourcesUsed', { count: sources.length }) }}</TraceTitle>
        </TraceLine>
      </TraceCollapsibleTrigger>
      <TraceCollapsibleContent>
        <div class="flex flex-col gap-1.5">
          <div v-for="source in sources" :key="source.id" class="flex items-center justify-between gap-2 text-xs">
            <RouterLink
              v-if="source.url.startsWith('/')"
              :to="source.url"
              class="inline-flex items-center gap-1.5 font-mono text-primary hover:underline"
            >
              <span>{{ source.title }}</span>
              <ExternalLink class="size-3" aria-hidden="true" />
            </RouterLink>
            <a
              v-else
              :href="source.url"
              target="_blank"
              rel="noopener noreferrer"
              class="inline-flex items-center gap-1.5 font-mono text-primary hover:underline"
            >
              <span>{{ source.title }}</span>
              <ExternalLink class="size-3" aria-hidden="true" />
            </a>
            <TraceDescription v-if="source.description" class="truncate text-xs">
              {{ source.description }}
            </TraceDescription>
          </div>
        </div>
      </TraceCollapsibleContent>
    </TraceCollapsible>
  </Trace>
</template>

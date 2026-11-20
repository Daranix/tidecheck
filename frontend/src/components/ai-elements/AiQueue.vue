<script setup lang="ts">
import { CheckCircle2, CircleAlert, Clock3, ListOrdered } from '@lucide/vue'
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
import type { AiQueueEntry } from '@/lib/ai/types'

const { items, defaultOpen = true } = defineProps<{
  items: AiQueueEntry[]
  defaultOpen?: boolean
}>()

const { t } = useTidecheckI18n()
const open = shallowRef(defaultOpen)

const pendingItems = computed(() => items.filter((item) => item.status === 'pending'))
const completedItems = computed(() => items.filter((item) => item.status !== 'pending'))
</script>

<template>
  <Trace v-if="items.length > 0" data-slot="ai-queue">
    <TraceCollapsible v-model:open="open">
      <TraceCollapsibleTrigger>
        <TraceLine :status="pendingItems.length > 0 ? 'running' : undefined">
          <TraceIcon>
            <Spinner v-if="pendingItems.length > 0" class="size-3.5" />
            <ListOrdered v-else />
          </TraceIcon>
          <TraceTitle>{{ t('aiChat.queueTitle') }}</TraceTitle>
          <TraceDescription class="flex items-center gap-1.5">
            <Badge v-if="pendingItems.length > 0" variant="outline" class="font-mono text-xs">
              {{ t('aiChat.queuePending') }}: {{ pendingItems.length }}
            </Badge>
            <Badge variant="secondary" class="font-mono text-xs">
              {{ t('aiChat.queueCompleted') }}: {{ completedItems.length }}
            </Badge>
          </TraceDescription>
        </TraceLine>
      </TraceCollapsibleTrigger>

      <TraceCollapsibleContent>
        <div class="flex flex-col gap-3">
          <div v-if="pendingItems.length > 0" class="flex flex-col gap-1.5">
            <span class="label-micro text-muted-foreground">{{ t('aiChat.queuePending') }}</span>
            <TraceLine v-for="entry in pendingItems" :key="entry.id" status="running">
              <TraceIcon>
                <Clock3 />
              </TraceIcon>
              <TraceTitle>{{ entry.label }}</TraceTitle>
              <TraceDescription v-if="entry.detail">{{ entry.detail }}</TraceDescription>
            </TraceLine>
          </div>

          <div v-if="completedItems.length > 0" class="flex flex-col gap-1.5">
            <span class="label-micro text-muted-foreground">{{ t('aiChat.queueCompleted') }}</span>
            <TraceLine
              v-for="entry in completedItems"
              :key="entry.id"
              :status="entry.status === 'error' ? 'error' : undefined"
            >
              <TraceIcon>
                <CircleAlert v-if="entry.status === 'error'" />
                <CheckCircle2 v-else class="text-primary" />
              </TraceIcon>
              <TraceTitle>{{ entry.label }}</TraceTitle>
              <TraceDescription v-if="entry.detail">{{ entry.detail }}</TraceDescription>
            </TraceLine>
          </div>
        </div>
      </TraceCollapsibleContent>
    </TraceCollapsible>
  </Trace>
</template>

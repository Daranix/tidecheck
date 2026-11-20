<script setup lang="ts">
import { CalendarClock, ListChecks, ScanSearch, ShieldCheck } from '@lucide/vue'
import { computed } from 'vue'
import { Button } from '@/components/ui/button'
import { useTidecheckI18n } from '@/i18n'

const { disabled = false } = defineProps<{
  disabled?: boolean
}>()

const emit = defineEmits<{
  select: [prompt: string]
}>()

const { t } = useTidecheckI18n()

const suggestions = computed(() => [
  {
    id: 'scan-now',
    icon: ScanSearch,
    label: t('aiChat.suggestionScanNow'),
  },
  {
    id: 'schedule-daily',
    icon: CalendarClock,
    label: t('aiChat.suggestionScheduleDaily'),
  },
  {
    id: 'schedule-weekly',
    icon: ShieldCheck,
    label: t('aiChat.suggestionScheduleWeekly'),
  },
  {
    id: 'list-status',
    icon: ListChecks,
    label: t('aiChat.suggestionListStatus'),
  },
])
</script>

<template>
  <div
    data-slot="ai-suggestion"
    class="scroll-fade-x scrollbar-none flex items-center gap-2 overflow-x-auto py-1"
  >
    <Button
      v-for="item in suggestions"
      :key="item.id"
      type="button"
      variant="outline"
      size="sm"
      class="shrink-0 text-xs"
      :disabled="disabled"
      @click="emit('select', item.label)"
    >
      <component :is="item.icon" data-icon="inline-start" aria-hidden="true" />
      <span>{{ item.label }}</span>
    </Button>
  </div>
</template>

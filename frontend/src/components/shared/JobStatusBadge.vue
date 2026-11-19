<script setup lang="ts">
import { CheckCircle2, Clock, Loader2, XCircle } from '@lucide/vue'
import { computed, type Component } from 'vue'
import type { JobStatus } from '@/api/types'
import { Badge } from '@/components/ui/badge'
import { useDomainLabels } from '@/i18n/domain'
import { cn } from '@/lib/utils'

const { status } = defineProps<{
  status: JobStatus
}>()

const { jobStatusLabels } = useDomainLabels()

const STATUS_CONFIG: Record<JobStatus, { icon: Component; classes: string; spin?: boolean }> = {
  QUEUED: {
    icon: Clock,
    classes: 'border-border bg-muted text-muted-foreground',
  },
  RUNNING: {
    icon: Loader2,
    classes: 'border-status-running/30 bg-status-running-bg text-status-running',
    spin: true,
  },
  COMPLETED: {
    icon: CheckCircle2,
    classes: 'border-status-success/30 bg-status-success-bg text-status-success',
  },
  FAILED: {
    icon: XCircle,
    classes: 'border-severity-critical/30 bg-severity-critical-bg text-severity-critical',
  },
}

const config = computed(() => STATUS_CONFIG[status] ?? STATUS_CONFIG.QUEUED)
</script>

<template>
  <Badge variant="outline" :class="cn('font-medium uppercase tracking-wider', config.classes)">
    <component
      :is="config.icon"
      :class="cn(config.spin && 'motion-safe:animate-spin')"
      aria-hidden="true"
    />
    <span>{{ jobStatusLabels[status] }}</span>
  </Badge>
</template>

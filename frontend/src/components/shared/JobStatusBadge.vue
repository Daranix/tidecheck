<script setup lang="ts">
import { AlertTriangle, Ban, CheckCircle2, Clock, Loader2, XCircle } from '@lucide/vue'
import { computed, type Component } from 'vue'
import type { JobStatus } from '@/api/types'
import { Badge } from '@/components/ui/badge'
import { useTidecheckI18n } from '@/i18n'
import { useDomainLabels } from '@/i18n/domain'
import { cn } from '@/lib/utils'

const { status, partial = false } = defineProps<{
  status: JobStatus
  /** The job completed but at least one scanner failed: shows an intermediate state. */
  partial?: boolean
}>()

const { jobStatusLabels } = useDomainLabels()
const { t } = useTidecheckI18n()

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
  CANCELLED: {
    icon: Ban,
    classes: 'border-border bg-muted text-muted-foreground',
  },
}

const PARTIAL_CONFIG: { icon: Component; classes: string; spin?: boolean } = {
  icon: AlertTriangle,
  classes: 'border-severity-medium/30 bg-severity-medium-bg text-severity-medium',
}

const isPartial = computed(() => status === 'COMPLETED' && partial)
const config = computed(() =>
  isPartial.value ? PARTIAL_CONFIG : STATUS_CONFIG[status] ?? STATUS_CONFIG.QUEUED,
)
const label = computed(() => (isPartial.value ? t('jobStatus.PARTIAL') : jobStatusLabels.value[status]))
</script>

<template>
  <Badge variant="outline" :class="cn('font-medium uppercase tracking-wider', config.classes)">
    <component
      :is="config.icon"
      :class="cn(config.spin && 'motion-safe:animate-spin')"
      aria-hidden="true"
    />
    <span>{{ label }}</span>
  </Badge>
</template>

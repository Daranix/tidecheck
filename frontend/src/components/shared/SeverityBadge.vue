<script setup lang="ts">
import {
  CircleAlert,
  HelpCircle,
  Info,
  OctagonAlert,
  TriangleAlert,
} from '@lucide/vue'
import { computed, type Component } from 'vue'
import type { Severity } from '@/api/types'
import { Badge } from '@/components/ui/badge'
import { useDomainLabels } from '@/i18n/domain'
import { cn } from '@/lib/utils'

const { severity } = defineProps<{
  severity: Severity
}>()

const { severityLabels } = useDomainLabels()

const SEVERITY_CONFIG: Record<Severity, { icon: Component; classes: string }> = {
  CRITICAL: {
    icon: OctagonAlert,
    classes: 'border-severity-critical/30 bg-severity-critical-bg text-severity-critical',
  },
  HIGH: {
    icon: TriangleAlert,
    classes: 'border-severity-high/30 bg-severity-high-bg text-severity-high',
  },
  MEDIUM: {
    icon: CircleAlert,
    classes: 'border-severity-medium/30 bg-severity-medium-bg text-severity-medium',
  },
  LOW: {
    icon: Info,
    classes: 'border-severity-low/30 bg-severity-low-bg text-severity-low',
  },
  INFO: {
    icon: Info,
    classes: 'border-severity-info/30 bg-severity-info-bg text-severity-info',
  },
  UNKNOWN: {
    icon: HelpCircle,
    classes: 'border-severity-unknown/30 bg-severity-unknown-bg text-severity-unknown',
  },
}

const config = computed(() => SEVERITY_CONFIG[severity] ?? SEVERITY_CONFIG.UNKNOWN)
</script>

<template>
  <Badge variant="outline" :class="cn('font-semibold tracking-wide', config.classes)">
    <component :is="config.icon" aria-hidden="true" />
    <span>{{ severityLabels[severity] }}</span>
  </Badge>
</template>

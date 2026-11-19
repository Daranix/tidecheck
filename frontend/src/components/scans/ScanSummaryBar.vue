<script setup lang="ts">
import { computed } from 'vue'
import type { ImageScanOverviewView } from '@/api/types'
import { useTidecheckI18n } from '@/i18n'
import { cn } from '@/lib/utils'
import { countScanFilters, type ScanFilter } from '@/lib/scanFilters'

const { items } = defineProps<{
  items: readonly ImageScanOverviewView[]
}>()

const filter = defineModel<ScanFilter>('filter', { default: 'all' })

const { t } = useTidecheckI18n()

const counts = computed(() => countScanFilters(items))

interface Bucket {
  value: ScanFilter
  label: string
  count: number
  danger?: boolean
}

const buckets = computed<Bucket[]>(() => [
  { value: 'all', label: t('scans.summaryAll'), count: counts.value.total },
  { value: 'success', label: t('scans.summarySuccess'), count: counts.value.success },
  {
    value: 'failing',
    label: t('scans.summaryFailing'),
    count: counts.value.failing,
    danger: true,
  },
  { value: 'never', label: t('scans.summaryNeverScanned'), count: counts.value.never },
])

function select(next: ScanFilter): void {
  filter.value = next
}
</script>

<template>
  <div
    role="group"
    :aria-label="t('scans.imagesTitle')"
    class="grid grid-cols-2 divide-x divide-y divide-border border border-border bg-card sm:grid-cols-4 sm:divide-y-0"
  >
    <button
      v-for="bucket in buckets"
      :key="bucket.value"
      type="button"
      :aria-pressed="filter === bucket.value"
      :class="
        cn(
          'flex flex-col items-start gap-1.5 px-4 py-3 text-left transition-colors',
          filter === bucket.value
            ? 'bg-primary text-primary-foreground'
            : 'hover:bg-muted/60',
        )
      "
      @click="select(bucket.value)"
    >
      <span
        :class="
          cn(
            'label-micro',
            filter === bucket.value ? 'text-primary-foreground/75' : 'text-muted-foreground',
          )
        "
      >
        {{ bucket.label }}
      </span>
      <span
        :class="
          cn(
            'font-mono text-2xl leading-none font-medium tabular-nums',
            filter === bucket.value
              ? 'text-primary-foreground'
              : bucket.danger && bucket.count > 0
                ? 'text-severity-critical'
                : 'text-foreground',
          )
        "
      >
        {{ bucket.count }}
      </span>
    </button>
  </div>
</template>

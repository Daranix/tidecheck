<script setup lang="ts">
import { computed } from 'vue'
import type { ImageScanOverviewView } from '@/api/types'
import { useTidecheckI18n } from '@/i18n'
import { cn } from '@/lib/utils'
import type { ScanFilter } from '@/lib/scanFilters'
import { countScanBuckets, type ScanBucket } from './scanBuckets'

const { items } = defineProps<{
  items: readonly ImageScanOverviewView[]
}>()

const filter = defineModel<ScanFilter>('filter', { default: 'all' })

const { t } = useTidecheckI18n()

const counts = computed(() => countScanBuckets(items))

interface Bucket<TValue extends ScanBucket> {
  value: TValue
  label: string
  count: number
  danger?: boolean
}

const filterableBuckets = computed<Bucket<ScanFilter>[]>(() => [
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

/** In-flight and terminal states are shown for coherence with the total, not as filters. */
const statusBuckets = computed<Bucket<'running' | 'partial' | 'cancelled'>[]>(() => [
  { value: 'running', label: t('scans.summaryRunning'), count: counts.value.running },
  { value: 'partial', label: t('scans.summaryPartial'), count: counts.value.partial },
  { value: 'cancelled', label: t('scans.summaryCancelled'), count: counts.value.cancelled },
])

function select(next: ScanFilter): void {
  filter.value = next
}
</script>

<template>
  <div
    role="group"
    :aria-label="t('scans.imagesTitle')"
    class="grid grid-cols-2 divide-x divide-y divide-border border border-border bg-card sm:grid-cols-3 lg:grid-cols-7"
  >
    <button
      v-for="bucket in filterableBuckets"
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
    <div
      v-for="bucket in statusBuckets"
      :key="bucket.value"
      class="flex flex-col items-start gap-1.5 px-4 py-3"
    >
      <span class="label-micro text-muted-foreground">{{ bucket.label }}</span>
      <span class="font-mono text-2xl leading-none font-medium tabular-nums text-foreground">
        {{ bucket.count }}
      </span>
    </div>
  </div>
</template>

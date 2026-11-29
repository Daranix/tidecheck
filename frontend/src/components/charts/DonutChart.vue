<script lang="ts">
export interface DonutSegment {
  id: string
  label: string
  value: number
  color: string
  to?: string
}
</script>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import { useTidecheckI18n } from '@/i18n'

const RADIUS = 44
const CIRCUMFERENCE = 2 * Math.PI * RADIUS

const {
  segments,
  centerValue,
  centerLabel,
  ariaLabel,
} = defineProps<{
  segments: readonly DonutSegment[]
  centerValue?: string | number
  centerLabel?: string
  ariaLabel?: string
}>()

const emit = defineEmits<{
  select: [id: string]
}>()

const { n } = useTidecheckI18n()

const total = computed(() =>
  segments.reduce((sum, segment) => sum + Math.max(0, segment.value), 0),
)

const arcs = computed(() => {
  const sum = total.value
  if (sum <= 0) return []

  let offset = 0
  return segments
    .filter((segment) => segment.value > 0)
    .map((segment) => {
      const length = (segment.value / sum) * CIRCUMFERENCE
      const currentOffset = offset
      offset += length
      return {
        ...segment,
        length,
        gap: Math.max(0, CIRCUMFERENCE - length),
        dashoffset: -currentOffset,
        percent: Math.round((segment.value / sum) * 100),
      }
    })
})

const displayCenterValue = computed(() =>
  centerValue !== undefined ? centerValue : n(total.value, 'integer'),
)
</script>

<template>
  <div class="flex flex-col items-center gap-4 sm:flex-row sm:items-center">
    <div class="relative size-32 shrink-0">
      <svg
        viewBox="0 0 120 120"
        class="size-32"
        :role="ariaLabel ? 'img' : undefined"
        :aria-label="ariaLabel"
        :aria-hidden="!ariaLabel ? 'true' : undefined"
      >
        <title v-if="ariaLabel">{{ ariaLabel }}</title>
        <circle
          cx="60"
          cy="60"
          :r="RADIUS"
          fill="none"
          stroke="var(--muted)"
          stroke-width="14"
        />
        <circle
          v-for="arc in arcs"
          :key="arc.id"
          cx="60"
          cy="60"
          :r="RADIUS"
          fill="none"
          :stroke="arc.color"
          stroke-width="14"
          stroke-linecap="butt"
          :stroke-dasharray="`${arc.length} ${arc.gap}`"
          :stroke-dashoffset="arc.dashoffset"
          transform="rotate(-90 60 60)"
        >
          <title>{{ `${arc.label}: ${n(arc.value, 'integer')} (${arc.percent}%)` }}</title>
        </circle>
      </svg>

      <div class="pointer-events-none absolute inset-0 flex flex-col items-center justify-center text-center">
        <span class="font-mono text-lg font-semibold leading-none text-foreground tabular-nums">
          {{ displayCenterValue }}
        </span>
        <span
          v-if="centerLabel"
          class="mt-1 max-w-20 truncate text-[10px] uppercase tracking-wider text-muted-foreground"
        >
          {{ centerLabel }}
        </span>
      </div>
    </div>

    <ul role="list" class="flex w-full min-w-0 flex-1 flex-col gap-1">
      <li v-for="arc in arcs" :key="arc.id">
        <RouterLink
          v-if="arc.to"
          :to="arc.to"
          class="flex items-center justify-between gap-2 px-1.5 py-1 text-xs transition-colors hover:bg-muted/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          <span class="flex min-w-0 items-center gap-2">
            <span
              class="size-2.5 shrink-0"
              :style="{ backgroundColor: arc.color }"
              aria-hidden="true"
            />
            <span class="truncate text-foreground">{{ arc.label }}</span>
          </span>
          <span class="shrink-0 font-mono text-foreground tabular-nums">
            {{ n(arc.value, 'integer') }}
            <span class="text-muted-foreground">({{ arc.percent }}%)</span>
          </span>
        </RouterLink>
        <button
          v-else
          type="button"
          class="flex w-full items-center justify-between gap-2 px-1.5 py-1 text-left text-xs transition-colors hover:bg-muted/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
          @click="emit('select', arc.id)"
        >
          <span class="flex min-w-0 items-center gap-2">
            <span
              class="size-2.5 shrink-0"
              :style="{ backgroundColor: arc.color }"
              aria-hidden="true"
            />
            <span class="truncate text-foreground">{{ arc.label }}</span>
          </span>
          <span class="shrink-0 font-mono text-foreground tabular-nums">
            {{ n(arc.value, 'integer') }}
            <span class="text-muted-foreground">({{ arc.percent }}%)</span>
          </span>
        </button>
      </li>
    </ul>
  </div>
</template>

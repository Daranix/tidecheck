<script lang="ts">
export interface BarSegment {
  id: string
  label: string
  value: number
  color: string
}

export interface HorizontalBarItem {
  id: string
  label: string
  sublabel?: string
  value: number
  color?: string
  to?: string
  segments?: readonly BarSegment[]
}
</script>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import { useTidecheckI18n } from '@/i18n'

const { items, ariaLabel } = defineProps<{
  items: readonly HorizontalBarItem[]
  ariaLabel?: string
}>()

const emit = defineEmits<{
  select: [id: string]
}>()

const { n } = useTidecheckI18n()

const maxVal = computed(() =>
  Math.max(1, ...items.map((item) => Math.max(0, item.value))),
)

function barWidthPercent(value: number): string {
  if (value <= 0) return '0%'
  const pct = Math.min(100, Math.max(2, (value / maxVal.value) * 100))
  return `${pct.toFixed(2)}%`
}

function segmentWidthPercent(segmentValue: number, itemTotal: number): string {
  if (segmentValue <= 0 || itemTotal <= 0) return '0%'
  return `${((segmentValue / itemTotal) * 100).toFixed(2)}%`
}
</script>

<template>
  <ul role="list" :aria-label="ariaLabel" class="flex flex-col gap-2.5">
    <li v-for="item in items" :key="item.id">
      <RouterLink
        v-if="item.to"
        :to="item.to"
        class="flex flex-col gap-1 p-1 transition-colors hover:bg-muted/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
      >
        <div class="flex items-baseline justify-between gap-2 text-xs">
          <span class="flex min-w-0 items-baseline gap-1.5">
            <span class="truncate font-mono text-foreground" :title="item.label">
              {{ item.label }}
            </span>
            <span v-if="item.sublabel" class="shrink-0 text-[11px] text-muted-foreground">
              {{ item.sublabel }}
            </span>
          </span>
          <span class="shrink-0 font-mono font-semibold text-foreground tabular-nums">
            {{ n(item.value, 'integer') }}
          </span>
        </div>
        <div
          class="h-2 w-full overflow-hidden bg-muted"
          :title="`${item.label}: ${n(item.value, 'integer')}`"
        >
          <div
            v-if="item.segments?.length"
            class="flex h-full"
            :style="{ width: barWidthPercent(item.value) }"
          >
            <div
              v-for="seg in item.segments"
              :key="seg.id"
              class="h-full"
              :title="`${seg.label}: ${n(seg.value, 'integer')}`"
              :style="{
                width: segmentWidthPercent(seg.value, item.value),
                backgroundColor: seg.color,
              }"
            />
          </div>
          <div
            v-else
            class="h-full"
            :style="{
              width: barWidthPercent(item.value),
              backgroundColor: item.color ?? 'var(--primary)',
            }"
          />
        </div>
      </RouterLink>

      <button
        v-else
        type="button"
        class="flex w-full flex-col gap-1 p-1 text-left transition-colors hover:bg-muted/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
        @click="emit('select', item.id)"
      >
        <div class="flex items-baseline justify-between gap-2 text-xs">
          <span class="flex min-w-0 items-baseline gap-1.5">
            <span class="truncate font-mono text-foreground" :title="item.label">
              {{ item.label }}
            </span>
            <span v-if="item.sublabel" class="shrink-0 text-[11px] text-muted-foreground">
              {{ item.sublabel }}
            </span>
          </span>
          <span class="shrink-0 font-mono font-semibold text-foreground tabular-nums">
            {{ n(item.value, 'integer') }}
          </span>
        </div>
        <div
          class="h-2 w-full overflow-hidden bg-muted"
          :title="`${item.label}: ${n(item.value, 'integer')}`"
        >
          <div
            v-if="item.segments?.length"
            class="flex h-full"
            :style="{ width: barWidthPercent(item.value) }"
          >
            <div
              v-for="seg in item.segments"
              :key="seg.id"
              class="h-full"
              :title="`${seg.label}: ${n(seg.value, 'integer')}`"
              :style="{
                width: segmentWidthPercent(seg.value, item.value),
                backgroundColor: seg.color,
              }"
            />
          </div>
          <div
            v-else
            class="h-full"
            :style="{
              width: barWidthPercent(item.value),
              backgroundColor: item.color ?? 'var(--primary)',
            }"
          />
        </div>
      </button>
    </li>
  </ul>
</template>

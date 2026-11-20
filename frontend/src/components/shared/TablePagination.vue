<script setup lang="ts">
import { ChevronLeft, ChevronRight } from '@lucide/vue'
import { computed } from 'vue'
import { Button } from '@/components/ui/button'

const page = defineModel<number>('page', { default: 1 })
const pageSize = defineModel<number>('pageSize', { default: 100 })

const { totalItems, totalPages } = defineProps<{
  totalItems: number
  totalPages: number
}>()

const rangeStart = computed(() => (totalItems === 0 ? 0 : (page.value - 1) * pageSize.value + 1))
const rangeEnd = computed(() => Math.min(page.value * pageSize.value, totalItems))

function prev(): void {
  page.value = Math.max(1, page.value - 1)
}

function next(): void {
  page.value = Math.min(totalPages, page.value + 1)
}
</script>

<template>
  <div
    v-if="totalItems > pageSize || totalPages > 1"
    class="flex flex-wrap items-center justify-between gap-3 border border-border bg-card px-4 py-2.5 text-xs text-muted-foreground"
  >
    <span class="font-mono tabular-nums">
      {{ rangeStart }}–{{ rangeEnd }} / {{ totalItems }}
    </span>
    <div class="flex items-center gap-2">
      <Button
        type="button"
        variant="outline"
        size="icon-xs"
        :disabled="page <= 1"
        aria-label="Previous page"
        @click="prev"
      >
        <ChevronLeft aria-hidden="true" />
      </Button>
      <span class="min-w-12 text-center font-mono tabular-nums text-foreground">
        {{ page }} / {{ totalPages }}
      </span>
      <Button
        type="button"
        variant="outline"
        size="icon-xs"
        :disabled="page >= totalPages"
        aria-label="Next page"
        @click="next"
      >
        <ChevronRight aria-hidden="true" />
      </Button>
    </div>
  </div>
</template>

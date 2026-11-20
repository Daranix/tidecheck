<script setup lang="ts">
import { ArrowDown, ArrowUp, ArrowUpDown } from '@lucide/vue'
import { TableHead } from '@/components/ui/table'
import type { SortDirection } from '@/lib/imageSort'

const { label, active, direction } = defineProps<{
  label: string
  active: boolean
  direction: SortDirection
}>()

const emit = defineEmits<{
  sort: []
}>()
</script>

<template>
  <TableHead :aria-sort="active ? (direction === 'asc' ? 'ascending' : 'descending') : 'none'">
    <button
      type="button"
      class="inline-flex items-center gap-1 font-medium text-inherit transition-colors hover:text-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
      @click="emit('sort')"
    >
      <span>{{ label }}</span>
      <ArrowUp v-if="active && direction === 'asc'" class="size-3.5" aria-hidden="true" />
      <ArrowDown v-else-if="active" class="size-3.5" aria-hidden="true" />
      <ArrowUpDown v-else class="size-3.5 opacity-45" aria-hidden="true" />
    </button>
  </TableHead>
</template>

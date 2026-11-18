<script setup lang="ts">
import { Skeleton } from '@/components/ui/skeleton'

const { rows = 5, columns = 4 } = defineProps<{
  rows?: number
  columns?: number
}>()
</script>

<template>
  <div class="flex flex-col gap-3 p-4" aria-busy="true">
    <div
      v-for="row in rows"
      :key="row"
      class="grid items-center gap-4"
      :style="{ gridTemplateColumns: `repeat(${columns}, minmax(0, 1fr))` }"
    >
      <Skeleton
        v-for="col in columns"
        :key="col"
        class="h-4 w-full"
      />
    </div>
  </div>
</template>

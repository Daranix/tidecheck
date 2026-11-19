<script setup lang="ts">
import { computed } from 'vue'

const { message, truncate = false } = defineProps<{
  message: string | null
  truncate?: boolean
}>()

const text = computed(() => (message ?? '').trim())

const causes = computed(() =>
  text.value
    .split(' | ')
    .map((cause) => cause.trim())
    .filter((cause) => cause.length > 0),
)
</script>

<template>
  <span v-if="truncate && text" class="block max-w-xs truncate text-xs" :title="text">
    {{ text }}
  </span>
  <ul v-else-if="causes.length" class="flex flex-col gap-1 text-xs">
    <li v-for="(cause, index) in causes" :key="index" class="break-words">
      {{ cause }}
    </li>
  </ul>
</template>

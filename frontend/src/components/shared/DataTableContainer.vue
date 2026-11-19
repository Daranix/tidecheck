<script setup lang="ts">
defineProps<{
  labelId?: string
  ariaLabel?: string
}>()
</script>

<template>
  <div
    tabindex="0"
    role="region"
    :aria-labelledby="labelId"
    :aria-label="!labelId ? ariaLabel : undefined"
    class="table-region rounded-none border border-border bg-card"
  >
    <slot />
  </div>
</template>

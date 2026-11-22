<script setup lang="ts">
import { cn } from '@/lib/utils'

type LogoSize = 'sm' | 'md' | 'lg'

const SIZE_CLASSES: Record<LogoSize, string> = {
  sm: 'size-7',
  md: 'size-8',
  lg: 'size-9',
}

const { size = 'md', class: className } = defineProps<{
  size?: LogoSize
  class?: string
}>()
</script>

<template>
  <svg
    data-slot="tidecheck-logo"
    viewBox="0 0 36 36"
    fill="none"
    aria-hidden="true"
    :class="cn('shrink-0 text-primary', SIZE_CLASSES[size], className)"
  >
    <!-- Faceted container hull -->
    <path
      d="M11 2.5H25L33.5 11V25L25 33.5H11L2.5 25V11L11 2.5Z"
      fill="currentColor"
      fill-opacity="0.1"
      stroke="currentColor"
      stroke-width="1.9"
      stroke-linejoin="miter"
    />
    <!-- Submerged tidal basin inset inside the hull -->
    <path
      d="M5.5 22.2C9.2 19.2 12.8 25 18 21.8C23.2 18.6 26.8 23.8 30.5 20.8V24.2L24.2 30.5H11.8L5.5 24.2V22.2Z"
      fill="currentColor"
      fill-opacity="0.24"
    />
    <!-- Primary tidal wave crest -->
    <path
      d="M5.5 22.2C9.2 19.2 12.8 25 18 21.8C23.2 18.6 26.8 23.8 30.5 20.8"
      stroke="currentColor"
      stroke-width="2"
      stroke-linecap="round"
    />
    <!-- Secondary deep swell echo -->
    <path
      d="M9.5 26.6C13.2 24.6 16 28.2 19.8 26.2C22.8 24.6 25 26.8 26.8 25.8"
      stroke="currentColor"
      stroke-width="1.35"
      stroke-opacity="0.55"
      stroke-linecap="round"
    />
    <!-- Upper sonar sweep arc -->
    <path
      d="M9.7 16A7.8 7.8 0 0 1 20.2 8.7"
      stroke="currentColor"
      stroke-width="1.6"
      stroke-opacity="0.55"
      stroke-linecap="round"
    />
    <!-- Verified scan check vector -->
    <path
      d="M12.5 14.5L16.3 18.3L25.5 9.1"
      stroke="currentColor"
      stroke-width="2.35"
      stroke-linecap="square"
      stroke-linejoin="miter"
    />
  </svg>
</template>

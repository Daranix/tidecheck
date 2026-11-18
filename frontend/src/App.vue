<script setup lang="ts">
import { RouterView } from 'vue-router'
import { Toaster } from '@/components/ui/sonner'
import { TooltipProvider } from '@/components/ui/tooltip'
import { useTheme } from '@/composables/useTheme'

const { resolvedTheme } = useTheme()
</script>

<template>
  <TooltipProvider>
    <RouterView />
    <Toaster :theme="resolvedTheme" rich-colors position="bottom-right" />
  </TooltipProvider>
</template>

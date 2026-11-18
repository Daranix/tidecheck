<script setup lang="ts">
import { Monitor, Moon, Sun } from '@lucide/vue'
import type { AcceptableValue } from 'reka-ui'
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group'
import { isThemePreference, useTheme, type ThemePreference } from '@/composables/useTheme'
import { useTidecheckI18n } from '@/i18n'

const { theme, setTheme } = useTheme()
const { t } = useTidecheckI18n()

const options: Array<{ value: ThemePreference; icon: typeof Sun; key: 'system' | 'light' | 'dark' }> = [
  { value: 'system', icon: Monitor, key: 'system' },
  { value: 'light', icon: Sun, key: 'light' },
  { value: 'dark', icon: Moon, key: 'dark' },
]

function onUpdate(value: AcceptableValue | AcceptableValue[]): void {
  if (isThemePreference(value)) {
    setTheme(value)
  }
}
</script>

<template>
  <ToggleGroup
    type="single"
    variant="outline"
    size="sm"
    :model-value="theme"
    :aria-label="t('shell.theme')"
    class="w-full"
    @update:model-value="onUpdate"
  >
    <ToggleGroupItem
      v-for="option in options"
      :key="option.value"
      :value="option.value"
      :aria-label="t(`theme.${option.key}`)"
      :title="t(`theme.${option.key}`)"
      class="flex-1"
    >
      <component :is="option.icon" aria-hidden="true" />
      <span class="sr-only">{{ t(`theme.${option.key}`) }}</span>
    </ToggleGroupItem>
  </ToggleGroup>
</template>

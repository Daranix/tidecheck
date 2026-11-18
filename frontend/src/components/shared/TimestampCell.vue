<script setup lang="ts">
import { computed } from 'vue'
import { useTidecheckI18n, type AppLocale } from '@/i18n'
import {
  formatDateShort,
  formatDateTime,
  formatRelativeTime,
  toIsoAttribute,
  type DateInput,
} from '@/lib/date'

const { value, mode = 'relative' } = defineProps<{
  value: DateInput
  mode?: 'relative' | 'short' | 'datetime'
}>()

const { locale, t } = useTidecheckI18n()

const currentLocale = computed(() => (locale.value === 'es' ? 'es' : 'en') as AppLocale)
const iso = computed(() => toIsoAttribute(value))
const fullDateTime = computed(() => formatDateTime(value, currentLocale.value))
const display = computed(() => {
  if (mode === 'datetime') return fullDateTime.value
  if (mode === 'short') return formatDateShort(value, currentLocale.value)
  return formatRelativeTime(value, currentLocale.value) ?? fullDateTime.value
})
</script>

<template>
  <time
    v-if="display && iso"
    :datetime="iso"
    :title="fullDateTime ?? undefined"
    class="whitespace-nowrap text-muted-foreground tabular-nums"
  >
    {{ display }}
  </time>
  <span v-else class="text-muted-foreground">{{ t('common.noValue') }}</span>
</template>

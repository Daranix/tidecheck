<script setup lang="ts">
import type { AcceptableValue } from 'reka-ui'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { useLocale } from '@/composables/useLocale'
import { isAppLocale, useTidecheckI18n } from '@/i18n'

const { t } = useTidecheckI18n()
const { locale, locales, localeNames, setLocale } = useLocale()

function onUpdate(value: AcceptableValue): void {
  if (isAppLocale(value)) {
    setLocale(value)
  }
}
</script>

<template>
  <Select :model-value="locale" @update:model-value="onUpdate">
    <SelectTrigger id="tidecheck-locale" class="w-full" :aria-label="t('shell.language')">
      <SelectValue />
    </SelectTrigger>
    <SelectContent>
      <SelectGroup>
        <SelectItem v-for="code in locales" :key="code" :value="code">
          {{ localeNames[code] }}
        </SelectItem>
      </SelectGroup>
    </SelectContent>
  </Select>
</template>

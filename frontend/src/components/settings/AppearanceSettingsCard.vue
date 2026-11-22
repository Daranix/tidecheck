<script setup lang="ts">
import { Palette } from '@lucide/vue'
import LocaleSelector from '@/components/shared/LocaleSelector.vue'
import ThemeToggle from '@/components/shared/ThemeToggle.vue'
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import { Field, FieldGroup, FieldLabel } from '@/components/ui/field'
import { useTidecheckI18n } from '@/i18n'

const { t } = useTidecheckI18n()
</script>

<template>
  <Card>
    <CardHeader>
      <CardTitle class="flex items-center gap-2">
        <Palette class="size-4 text-muted-foreground" aria-hidden="true" />
        {{ t('settings.appearance.title') }}
      </CardTitle>
      <CardDescription>{{ t('settings.appearance.description') }}</CardDescription>
    </CardHeader>
    <CardContent>
      <FieldGroup class="grid gap-5 sm:grid-cols-2">
        <Field>
          <FieldLabel>{{ t('settings.appearance.theme') }}</FieldLabel>
          <ThemeToggle />
        </Field>
        <Field>
          <FieldLabel for="tidecheck-locale">{{ t('settings.appearance.language') }}</FieldLabel>
          <LocaleSelector />
        </Field>
      </FieldGroup>
    </CardContent>
  </Card>
</template>

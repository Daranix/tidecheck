<script setup lang="ts">
import { AlertCircle, SlidersHorizontal } from '@lucide/vue'
import { computed, onMounted, shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import { apiFetch, ApiError } from '@/api/client'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
import {
  Field,
  FieldDescription,
  FieldError,
  FieldGroup,
  FieldLabel,
} from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Spinner } from '@/components/ui/spinner'
import { useSettingsStore } from '@/stores/settings'

interface ScanSettingsView {
  maxConcurrentScans: number
  pendingScans: number
  runningScans: number
}

const MIN_CONCURRENCY = 1
const MAX_CONCURRENCY = 32

const settings = useSettingsStore()

const view = shallowRef<ScanSettingsView | null>(null)
const draft = shallowRef<number>(5)
const loading = shallowRef(false)
const saving = shallowRef(false)
const error = shallowRef<string | null>(null)
const fieldError = shallowRef<string | null>(null)

const readOnly = computed(() => !settings.isAdmin)
const pending = computed(() => view.value?.pendingScans ?? 0)
const running = computed(() => view.value?.runningScans ?? 0)

function apply(next: ScanSettingsView): void {
  view.value = next
  draft.value = next.maxConcurrentScans
}

async function load(): Promise<void> {
  loading.value = true
  error.value = null
  try {
    apply(await apiFetch<ScanSettingsView>('/settings/scan'))
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'Unable to load scan settings'
  } finally {
    loading.value = false
  }
}

function onInput(value: string | number): void {
  draft.value = Number(value)
}

async function save(): Promise<void> {
  fieldError.value = null
  if (!Number.isInteger(draft.value) || draft.value < MIN_CONCURRENCY || draft.value > MAX_CONCURRENCY) {
    fieldError.value = `Scan concurrency must be between ${MIN_CONCURRENCY} and ${MAX_CONCURRENCY}`
    return
  }
  saving.value = true
  try {
    apply(await apiFetch<ScanSettingsView>('/settings/scan', {
      method: 'PUT',
      body: JSON.stringify({ maxConcurrentScans: draft.value }),
    }))
    toast.success('Scan concurrency updated')
  } catch (cause) {
    if (cause instanceof ApiError && cause.fields?.maxConcurrentScans) {
      fieldError.value = cause.fields.maxConcurrentScans
      return
    }
    error.value = cause instanceof Error ? cause.message : 'Unable to save scan settings'
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <Card>
    <CardHeader>
      <CardTitle class="flex items-center gap-2">
        <SlidersHorizontal class="size-4 text-muted-foreground" aria-hidden="true" />
        Scan concurrency
      </CardTitle>
      <CardDescription>
        How many scan jobs run in parallel. Changes apply without a restart.
      </CardDescription>
    </CardHeader>

    <form novalidate @submit.prevent="save">
      <CardContent class="flex flex-col gap-5">
        <Alert v-if="error" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>Error</AlertTitle>
          <AlertDescription>{{ error }}</AlertDescription>
        </Alert>

        <FieldGroup>
          <Field :data-invalid="!!fieldError || undefined" :data-disabled="readOnly || undefined">
            <FieldLabel for="settings-scan-concurrency">Scan concurrency</FieldLabel>
            <Input
              id="settings-scan-concurrency"
              type="number"
              :min="MIN_CONCURRENCY"
              :max="MAX_CONCURRENCY"
              :model-value="draft"
              :disabled="readOnly || loading"
              @update:model-value="onInput"
            />
            <FieldDescription>
              Effective value: {{ view?.maxConcurrentScans ?? draft }} ·
              Pending queue: {{ pending }} queued, {{ running }} running
              ({{ MIN_CONCURRENCY }}–{{ MAX_CONCURRENCY }}).
            </FieldDescription>
            <FieldError v-if="fieldError" :errors="[fieldError]" />
          </Field>
        </FieldGroup>
      </CardContent>

      <CardFooter class="justify-end pt-6">
        <Button type="submit" :disabled="readOnly || saving || loading">
          <Spinner v-if="saving" data-icon="inline-start" />
          Save concurrency
        </Button>
      </CardFooter>
    </form>
  </Card>
</template>

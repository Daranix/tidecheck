<script setup lang="ts">
import { AlertCircle, SlidersHorizontal } from '@lucide/vue'
import { useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import { ApiError } from '@/api/client'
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
import { Checkbox } from '@/components/ui/checkbox'
import {
  Field,
  FieldDescription,
  FieldError,
  FieldGroup,
  FieldLabel,
  FieldLegend,
  FieldSet,
} from '@/components/ui/field'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { SUPPORTED_SCANNERS, type ScannerName } from '@/schemas/constants'
import { createGeneralSettingsSchema } from '@/schemas/settings'
import { useSettingsStore } from '@/stores/settings'

const settings = useSettingsStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const formError = shallowRef<string | null>(null)

const readOnly = computed(() => !settings.isAdmin)
const validationSchema = computed(() => toZodTypedSchema(createGeneralSettingsSchema(t)))

function normalizeSupportedScanners(list: readonly string[]): ScannerName[] {
  const valid = list.filter((s): s is ScannerName =>
    (SUPPORTED_SCANNERS as readonly string[]).includes(s),
  )
  return valid.length > 0 ? valid : ['trivy', 'grype']
}

const { handleSubmit, errors, isSubmitting, resetForm, setFieldError, setFieldValue, values } =
  useForm({
    validationSchema,
    initialValues: {
      defaultScanners: normalizeSupportedScanners(settings.defaultScanners),
    },
    validateOnMount: false,
  })

watch(
  () => settings.data.general.defaultScanners,
  (nextScanners) => {
    resetForm({
      values: {
        defaultScanners: normalizeSupportedScanners(nextScanners),
      },
    })
  },
  { deep: true },
)

function toggleScanner(scanner: ScannerName, checked: boolean | 'indeterminate'): void {
  if (readOnly.value) return
  const current = [...(values.defaultScanners ?? [])]
  const next =
    checked === true
      ? Array.from(new Set([...current, scanner]))
      : current.filter((item) => item !== scanner)
  setFieldValue('defaultScanners', next, true)
}

const submit = handleSubmit(
  async (formValues) => {
    if (readOnly.value) return
    formError.value = null
    try {
      await settings.updateGeneral(formValues.defaultScanners)
      toast.success(t('settings.saved'))
    } catch (cause) {
      if (cause instanceof ApiError && cause.fields?.defaultScanners) {
        setFieldError('defaultScanners', cause.fields.defaultScanners)
        return
      }
      formError.value = cause instanceof Error ? cause.message : t('settings.saveFailed')
    }
  },
  ({ errors: validationErrors }) => {
    focusFirstInvalidField(formRef.value, validationErrors)
  },
)
</script>

<template>
  <Card>
    <CardHeader>
      <CardTitle class="flex items-center gap-2">
        <SlidersHorizontal class="size-4 text-muted-foreground" aria-hidden="true" />
        {{ t('settings.general.title') }}
      </CardTitle>
      <CardDescription>{{ t('settings.general.description') }}</CardDescription>
    </CardHeader>

    <form ref="formElement" novalidate @submit="submit">
      <CardContent class="flex flex-col gap-5">
        <Alert v-if="formError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ formError }}</AlertDescription>
        </Alert>

        <FieldSet
          :data-invalid="!!errors.defaultScanners || undefined"
          :data-disabled="readOnly || undefined"
        >
          <FieldLegend variant="label">{{ t('settings.general.defaultScanners') }}</FieldLegend>
          <FieldDescription>{{ t('settings.general.defaultScannersHint') }}</FieldDescription>
          <FieldGroup class="grid grid-cols-2 gap-3 sm:grid-cols-4">
            <Field
              v-for="scanner in SUPPORTED_SCANNERS"
              :key="scanner"
              orientation="horizontal"
              :data-disabled="readOnly || undefined"
            >
              <Checkbox
                :id="`settings-scanner-${scanner}`"
                :disabled="readOnly"
                :model-value="(values.defaultScanners ?? []).includes(scanner)"
                @update:model-value="(checked) => toggleScanner(scanner, checked)"
              />
              <FieldLabel
                :for="`settings-scanner-${scanner}`"
                class="font-mono text-sm font-normal"
              >
                {{ scanner }}
              </FieldLabel>
            </Field>
          </FieldGroup>
          <FieldError v-if="errors.defaultScanners" :errors="[errors.defaultScanners]" />
        </FieldSet>
      </CardContent>

      <CardFooter class="justify-end pt-6">
        <Button type="submit" :disabled="readOnly || isSubmitting">
          <Spinner v-if="isSubmitting" data-icon="inline-start" />
          {{ t('settings.general.save') }}
        </Button>
      </CardFooter>
    </form>
  </Card>
</template>

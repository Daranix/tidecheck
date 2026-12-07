<script setup lang="ts">
import { useForm } from 'vee-validate'
import { computed, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import type { ImageView } from '@/api/types'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Field,
  FieldError,
  FieldGroup,
  FieldLabel,
  FieldLegend,
  FieldSet,
} from '@/components/ui/field'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetFooter,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { SUPPORTED_SCANNERS, type ScannerName } from '@/schemas/constants'
import { createTriggerScanSchema } from '@/schemas/scans'
import { useImagesStore } from '@/stores/images'
import { useSettingsStore } from '@/stores/settings'

type ScanTarget = Pick<ImageView, 'id' | 'reference' | 'architecture'>

const open = defineModel<boolean>('open', { default: false })

const { image, targets } = defineProps<{
  image?: ScanTarget | null
  targets?: ScanTarget[]
}>()

const emit = defineEmits<{
  queued: []
}>()

const images = useImagesStore()
const settings = useSettingsStore()
const { t } = useTidecheckI18n()

function resolveDefaultScanners(): ScannerName[] {
  const valid = settings.defaultScanners.filter((s): s is ScannerName =>
    (SUPPORTED_SCANNERS as readonly string[]).includes(s),
  )
  return valid.length > 0 ? valid : ['trivy', 'grype']
}

const effectiveTargets = computed<ScanTarget[]>(() =>
  targets && targets.length ? targets : image ? [image] : [],
)

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const validationSchema = computed(() => toZodTypedSchema(createTriggerScanSchema(t)))

const { handleSubmit, errors, isSubmitting, resetForm, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    imageId: effectiveTargets.value[0]?.id ?? '',
    scanners: resolveDefaultScanners(),
  },
  validateOnMount: false,
})

watch(
  () => [open.value, effectiveTargets.value[0]?.id] as const,
  ([isOpen, nextId]) => {
    if (isOpen && nextId) {
      resetForm({
        values: {
          imageId: nextId,
          scanners: resolveDefaultScanners(),
        },
      })
    }
  },
)

function toggleScanner(scanner: ScannerName, checked: boolean | 'indeterminate'): void {
  const current = [...(values.scanners ?? [])]
  const next = checked === true
    ? Array.from(new Set([...current, scanner]))
    : current.filter((item) => item !== scanner)
  setFieldValue('scanners', next, true)
}

const submit = handleSubmit(
  async (formValues) => {
    try {
      for (const target of effectiveTargets.value) {
        await images.triggerScan(target.id, formValues.scanners)
      }
      toast.success(t('images.scanQueued'))
      open.value = false
      emit('queued')
    } catch (cause) {
      toast.error(cause instanceof Error ? cause.message : t('common.errorPrefix'))
    }
  },
  ({ errors: validationErrors }) => {
    focusFirstInvalidField(formRef.value, validationErrors)
  },
)
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-md">
      <SheetHeader>
        <SheetTitle>{{ t('images.scanTitle') }}</SheetTitle>
        <SheetDescription>
          {{
            effectiveTargets.length > 1
              ? t('images.bulkScanDescription', { count: effectiveTargets.length })
              : effectiveTargets[0]
                ? `${effectiveTargets[0].reference} (${effectiveTargets[0].architecture})`
                : t('images.scanDescription')
          }}
        </SheetDescription>
      </SheetHeader>

      <form
        ref="formElement"
        novalidate
        class="flex flex-1 flex-col gap-5 px-4 pb-4"
        @submit="submit"
      >
        <FieldSet :data-invalid="!!errors.scanners || undefined">
          <FieldLegend variant="label">{{ t('images.scanScanners') }}</FieldLegend>
          <FieldGroup class="gap-3">
            <Field
              v-for="scanner in SUPPORTED_SCANNERS"
              :key="scanner"
              orientation="horizontal"
            >
              <Checkbox
                :id="`scan-scanner-${scanner}`"
                :model-value="(values.scanners ?? []).includes(scanner)"
                @update:model-value="(checked) => toggleScanner(scanner, checked)"
              />
              <FieldLabel :for="`scan-scanner-${scanner}`" class="font-mono text-sm font-normal">
                {{ scanner }}
              </FieldLabel>
            </Field>
          </FieldGroup>
          <FieldError v-if="errors.scanners" :errors="[errors.scanners]" />
        </FieldSet>

        <SheetFooter class="mt-auto px-0">
          <Button type="button" variant="outline" @click="open = false">
            {{ t('common.cancel') }}
          </Button>
          <Button type="submit" :disabled="isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ t('images.scanSubmit') }}
          </Button>
        </SheetFooter>
      </form>
    </SheetContent>
  </Sheet>
</template>

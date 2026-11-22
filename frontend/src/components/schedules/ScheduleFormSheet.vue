<script setup lang="ts">
import { ChevronsUpDown } from '@lucide/vue'
import type { AcceptableValue } from 'reka-ui'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import type { ScheduleView } from '@/api/types'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  Field,
  FieldDescription,
  FieldError,
  FieldGroup,
  FieldLabel,
  FieldLegend,
  FieldSet,
} from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Spinner } from '@/components/ui/spinner'
import { Switch } from '@/components/ui/switch'
import { ToggleGroup, ToggleGroupItem } from '@/components/ui/toggle-group'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { SUPPORTED_SCANNERS, type ScannerName } from '@/schemas/constants'
import { createScheduleSchema } from '@/schemas/schedules'
import { useImagesStore } from '@/stores/images'
import { useSchedulesStore } from '@/stores/schedules'
import { useSettingsStore } from '@/stores/settings'
import ScheduleImagePickerDialog from './ScheduleImagePickerDialog.vue'

const CRON_PRESETS = [
  { id: 'daily', expression: '0 3 * * *' },
  { id: 'everySixHours', expression: '0 */6 * * *' },
  { id: 'weekly', expression: '0 2 * * 1' },
] as const

const open = defineModel<boolean>('open', { default: false })

const { schedule = null } = defineProps<{
  schedule?: ScheduleView | null
}>()

const images = useImagesStore()
const schedules = useSchedulesStore()
const settings = useSettingsStore()
const { t } = useTidecheckI18n()

function resolveDefaultScanners(): ScannerName[] {
  const valid = settings.defaultScanners.filter((s): s is ScannerName =>
    (SUPPORTED_SCANNERS as readonly string[]).includes(s),
  )
  return valid.length > 0 ? valid : ['trivy', 'grype']
}

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const imagePickerOpen = shallowRef(false)
const isEditing = computed(() => schedule !== null)
const validationSchema = computed(() => toZodTypedSchema(createScheduleSchema(t)))

const { handleSubmit, errors, isSubmitting, resetForm, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    name: '',
    imageId: null as number | null,
    cron: '0 3 * * *',
    scanners: resolveDefaultScanners(),
    enabled: true,
  },
  validateOnMount: false,
})

watch(
  () => [open.value, schedule] as const,
  ([isOpen, target]) => {
    if (!isOpen) return
    if (target) {
      const validScanners = target.scanners.filter((s): s is ScannerName =>
        (SUPPORTED_SCANNERS as readonly string[]).includes(s),
      )
      resetForm({
        values: {
          name: target.name,
          imageId: target.imageId,
          cron: target.cron,
          scanners: validScanners.length ? validScanners : ['trivy'],
          enabled: target.enabled,
        },
      })
    } else {
      resetForm({
        values: {
          name: '',
          imageId: null,
          cron: '0 3 * * *',
          scanners: resolveDefaultScanners(),
          enabled: true,
        },
      })
    }
  },
)

const activePreset = computed(() => {
  const current = (values.cron ?? '').trim()
  const match = CRON_PRESETS.find((preset) => preset.expression === current)
  return match ? match.id : 'custom'
})

const selectedImage = computed(() =>
  values.imageId == null ? null : (images.items.find((img) => img.id === values.imageId) ?? null),
)
const selectedScanners = computed(() => values.scanners ?? [])
const enabledValue = computed(() => Boolean(values.enabled))

function onPresetChange(value: AcceptableValue | AcceptableValue[]): void {
  if (typeof value !== 'string') return
  const preset = CRON_PRESETS.find((item) => item.id === value)
  if (preset) {
    setFieldValue('cron', preset.expression, true)
  }
}

function onImageSelected(value: number | null): void {
  setFieldValue('imageId', value, true)
}

function toggleScanner(scanner: ScannerName, checked: boolean | 'indeterminate'): void {
  const current = [...(values.scanners ?? [])]
  const next = checked === true
    ? Array.from(new Set([...current, scanner]))
    : current.filter((item) => item !== scanner)
  setFieldValue('scanners', next, true)
}

function onEnabledChange(checked: boolean): void {
  setFieldValue('enabled', checked)
}

const submit = handleSubmit(
  async (formValues) => {
    try {
      if (schedule) {
        await schedules.update(schedule.id, formValues)
        toast.success(t('schedules.updated'))
      } else {
        await schedules.create(formValues)
        toast.success(t('schedules.created'))
      }
      open.value = false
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
  <Dialog v-model:open="open">
    <DialogContent class="max-h-[90vh] overflow-y-auto sm:max-w-lg">
      <DialogHeader>
        <DialogTitle>
          {{ isEditing ? t('schedules.editTitle') : t('schedules.addTitle') }}
        </DialogTitle>
        <DialogDescription>
          {{ isEditing ? t('schedules.editDescription') : t('schedules.addDescription') }}
        </DialogDescription>
      </DialogHeader>

      <form
        ref="formElement"
        novalidate
        class="flex flex-col gap-5"
        @submit="submit"
      >
        <FieldGroup>
          <VeeField
            v-slot="{ componentField, errors: nameErrors }"
            name="name"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!nameErrors.length || undefined" :data-disabled="isEditing || undefined">
              <FieldLabel for="schedule-name">{{ t('schedules.name') }}</FieldLabel>
              <Input
                id="schedule-name"
                v-bind="componentField"
                :disabled="isEditing"
                placeholder="nightly-baseline"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="nameErrors.length ? 'true' : 'false'"
              />
              <FieldError v-if="nameErrors.length" :errors="nameErrors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ errors: imageErrors }" name="imageId">
            <Field :data-invalid="!!imageErrors.length || undefined">
              <FieldLabel for="schedule-image">{{ t('schedules.image') }}</FieldLabel>
              <Button
                id="schedule-image"
                type="button"
                variant="outline"
                role="combobox"
                aria-haspopup="dialog"
                :aria-expanded="imagePickerOpen"
                :aria-label="t('schedules.image')"
                :aria-invalid="imageErrors.length ? 'true' : 'false'"
                class="h-auto min-h-9 w-full justify-between gap-2 px-3 py-2 font-normal"
                @click="imagePickerOpen = true"
              >
                <span v-if="values.imageId === null" class="flex min-w-0 items-center gap-2">
                  <Badge variant="secondary">{{ t('schedules.allImages') }}</Badge>
                  <span class="truncate text-xs text-muted-foreground">
                    {{ t('schedules.allImagesDescription', { count: images.items.length }) }}
                  </span>
                </span>
                <span v-else-if="selectedImage" class="flex min-w-0 items-center gap-2 font-mono text-xs">
                  <span class="truncate text-foreground">{{ selectedImage.reference }}</span>
                  <Badge variant="outline" class="shrink-0">{{ selectedImage.architecture }}</Badge>
                </span>
                <span v-else class="text-muted-foreground">
                  {{ values.imageId != null && values.imageId > 0 ? `#${values.imageId}` : t('schedules.selectImage') }}
                </span>
                <ChevronsUpDown class="size-4 shrink-0 text-muted-foreground" aria-hidden="true" />
              </Button>
              <FieldDescription v-if="!images.items.length">
                {{ t('images.noImagesForSelect') }}
              </FieldDescription>
              <FieldError v-if="imageErrors.length" :errors="imageErrors" />
            </Field>
          </VeeField>

          <ScheduleImagePickerDialog
            v-model:open="imagePickerOpen"
            :model-value="values.imageId"
            :images="images.items"
            @update:model-value="onImageSelected"
          />

          <VeeField
            v-slot="{ componentField, errors: cronErrors }"
            name="cron"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!cronErrors.length || undefined">
              <FieldLabel for="schedule-cron">{{ t('schedules.cronLabel') }}</FieldLabel>
              <ToggleGroup
                type="single"
                variant="outline"
                size="sm"
                :model-value="activePreset"
                class="w-full flex-wrap"
                @update:model-value="onPresetChange"
              >
                <ToggleGroupItem v-for="preset in CRON_PRESETS" :key="preset.id" :value="preset.id">
                  {{ t(`schedules.cronPresets.${preset.id}`) }}
                </ToggleGroupItem>
                <ToggleGroupItem value="custom" disabled>
                  {{ t('schedules.cronPresets.custom') }}
                </ToggleGroupItem>
              </ToggleGroup>
              <Input
                id="schedule-cron"
                v-bind="componentField"
                class="font-mono"
                placeholder="0 3 * * *"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="cronErrors.length ? 'true' : 'false'"
              />
              <FieldError v-if="cronErrors.length" :errors="cronErrors" />
            </Field>
          </VeeField>

          <FieldSet :data-invalid="!!errors.scanners || undefined">
            <FieldLegend variant="label">{{ t('schedules.scanners') }}</FieldLegend>
            <FieldGroup class="grid grid-cols-2 gap-3">
              <Field
                v-for="scanner in SUPPORTED_SCANNERS"
                :key="scanner"
                orientation="horizontal"
              >
                <Checkbox
                  :id="`schedule-scanner-${scanner}`"
                  :model-value="selectedScanners.includes(scanner)"
                  @update:model-value="(checked) => toggleScanner(scanner, checked)"
                />
                <FieldLabel :for="`schedule-scanner-${scanner}`" class="font-mono text-sm font-normal">
                  {{ scanner }}
                </FieldLabel>
              </Field>
            </FieldGroup>
            <FieldError v-if="errors.scanners" :errors="[errors.scanners]" />
          </FieldSet>

          <Field orientation="horizontal">
            <Switch
              id="schedule-enabled"
              :model-value="enabledValue"
              @update:model-value="onEnabledChange"
            />
            <FieldLabel for="schedule-enabled" class="font-normal">
              {{ t('schedules.enabled') }}
            </FieldLabel>
          </Field>
        </FieldGroup>

        <DialogFooter class="pt-2">
          <Button type="button" variant="outline" @click="open = false">
            {{ t('common.cancel') }}
          </Button>
          <Button type="submit" :disabled="isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ isEditing ? t('common.save') : t('schedules.create') }}
          </Button>
        </DialogFooter>
      </form>
    </DialogContent>
  </Dialog>
</template>

<script setup lang="ts">
import { AlertCircle, FileText } from '@lucide/vue'
import { Field as VeeField, useForm } from 'vee-validate'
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
import {
  Field,
  FieldDescription,
  FieldError,
  FieldGroup,
  FieldLabel,
} from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { createBrandingSettingsSchema } from '@/schemas/settings'
import { useSettingsStore } from '@/stores/settings'

const MAX_LOGO_BYTES = 256 * 1024
const LOGO_TYPES = ['image/png', 'image/svg+xml'] as const

type BrandingField = 'companyName' | 'footerNote' | 'accentColor' | 'logo'

const settings = useSettingsStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const logoInput = useTemplateRef<HTMLInputElement>('logoInput')
const formError = shallowRef<string | null>(null)
const logoError = shallowRef<string | null>(null)

const readOnly = computed(() => !settings.isAdmin)
const validationSchema = computed(() => toZodTypedSchema(createBrandingSettingsSchema(t)))

const { handleSubmit, isSubmitting, resetForm, setFieldError, setFieldValue, values } =
  useForm({
    validationSchema,
    initialValues: {
      companyName: settings.data.branding.companyName,
      footerNote: settings.data.branding.footerNote,
      accentColor: settings.data.branding.accentColor,
      logo: settings.data.branding.logo,
    },
    validateOnMount: false,
  })

watch(
  () => settings.data.branding,
  (branding) => {
    resetForm({
      values: {
        companyName: branding.companyName,
        footerNote: branding.footerNote,
        accentColor: branding.accentColor,
        logo: branding.logo,
      },
    })
  },
  { deep: true },
)

function onLogoSelected(event: Event): void {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  logoError.value = null
  if (!(LOGO_TYPES as readonly string[]).includes(file.type)) {
    logoError.value = t('settings.branding.logoInvalidType')
    input.value = ''
    return
  }
  if (file.size > MAX_LOGO_BYTES) {
    logoError.value = t('settings.branding.logoTooLarge')
    input.value = ''
    return
  }
  const reader = new FileReader()
  reader.onload = () => {
    setFieldValue('logo', typeof reader.result === 'string' ? reader.result : '', true)
  }
  reader.readAsDataURL(file)
  input.value = ''
}

function clearLogo(): void {
  logoError.value = null
  setFieldValue('logo', '', true)
}

function pickAccentColor(event: Event): void {
  const value = (event.target as HTMLInputElement).value
  setFieldValue('accentColor', value, true)
}

const submit = handleSubmit(
  async (formValues) => {
    if (readOnly.value) return
    formError.value = null
    try {
      await settings.updateBranding({
        companyName: formValues.companyName,
        footerNote: formValues.footerNote,
        accentColor: formValues.accentColor,
        // null keeps the stored logo; a blank string clears it.
        logo: formValues.logo === settings.data.branding.logo ? null : formValues.logo,
      })
      toast.success(t('settings.saved'))
    } catch (cause) {
      if (cause instanceof ApiError && cause.fields) {
        const [field, message] = Object.entries(cause.fields)[0] ?? []
        if (field && message) {
          setFieldError(field as BrandingField, message)
          return
        }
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
        <FileText class="size-4 text-muted-foreground" aria-hidden="true" />
        {{ t('settings.branding.title') }}
      </CardTitle>
      <CardDescription>{{ t('settings.branding.description') }}</CardDescription>
    </CardHeader>

    <form ref="formElement" novalidate @submit="submit">
      <CardContent class="flex flex-col gap-5">
        <Alert v-if="formError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ formError }}</AlertDescription>
        </Alert>

        <FieldGroup>
          <VeeField
            v-slot="{ componentField, errors: fieldErrors }"
            name="companyName"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field
              :data-invalid="!!fieldErrors.length || undefined"
              :data-disabled="readOnly || undefined"
            >
              <FieldLabel for="settings-branding-company">
                {{ t('settings.branding.companyName') }}
              </FieldLabel>
              <Input
                id="settings-branding-company"
                v-bind="componentField"
                :disabled="readOnly"
                :placeholder="t('settings.branding.companyNamePlaceholder')"
                :aria-invalid="fieldErrors.length ? 'true' : 'false'"
              />
              <FieldError v-if="fieldErrors.length" :errors="fieldErrors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors: fieldErrors }"
            name="footerNote"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field
              :data-invalid="!!fieldErrors.length || undefined"
              :data-disabled="readOnly || undefined"
            >
              <FieldLabel for="settings-branding-footer">
                {{ t('settings.branding.footerNote') }}
              </FieldLabel>
              <Input
                id="settings-branding-footer"
                v-bind="componentField"
                :disabled="readOnly"
                :placeholder="t('settings.branding.footerNotePlaceholder')"
                :aria-invalid="fieldErrors.length ? 'true' : 'false'"
              />
              <FieldDescription>{{ t('settings.branding.footerNoteHint') }}</FieldDescription>
              <FieldError v-if="fieldErrors.length" :errors="fieldErrors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors: fieldErrors }"
            name="accentColor"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field
              :data-invalid="!!fieldErrors.length || undefined"
              :data-disabled="readOnly || undefined"
            >
              <FieldLabel for="settings-branding-accent">
                {{ t('settings.branding.accentColor') }}
              </FieldLabel>
              <div class="flex items-center gap-2">
                <input
                  type="color"
                  class="h-9 w-12 cursor-pointer rounded-md border border-input bg-transparent p-1 disabled:cursor-not-allowed disabled:opacity-50"
                  :value="values.accentColor"
                  :disabled="readOnly"
                  :aria-label="t('settings.branding.accentColor')"
                  @input="pickAccentColor"
                />
                <Input
                  id="settings-branding-accent"
                  v-bind="componentField"
                  class="w-32 font-mono"
                  :disabled="readOnly"
                  spellcheck="false"
                  :aria-invalid="fieldErrors.length ? 'true' : 'false'"
                />
              </div>
              <FieldError v-if="fieldErrors.length" :errors="fieldErrors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ errors: fieldErrors }" name="logo">
            <Field :data-invalid="!!fieldErrors.length || undefined" :data-disabled="readOnly || undefined">
              <FieldLabel>{{ t('settings.branding.logo') }}</FieldLabel>
              <div class="flex flex-wrap items-center gap-3">
                <img
                  v-if="values.logo"
                  :src="values.logo"
                  :alt="t('settings.branding.logo')"
                  class="h-10 max-w-32 object-contain"
                />
                <input
                  ref="logoInput"
                  type="file"
                  accept="image/png,image/svg+xml"
                  class="hidden"
                  :disabled="readOnly"
                  @change="onLogoSelected"
                />
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  :disabled="readOnly"
                  @click="logoInput?.click()"
                >
                  {{ t('settings.branding.logoChoose') }}
                </Button>
                <Button
                  v-if="values.logo"
                  type="button"
                  variant="ghost"
                  size="sm"
                  :disabled="readOnly"
                  @click="clearLogo"
                >
                  {{ t('settings.branding.logoRemove') }}
                </Button>
              </div>
              <FieldDescription>{{ t('settings.branding.logoHint') }}</FieldDescription>
              <p v-if="logoError" class="text-sm text-destructive">{{ logoError }}</p>
              <FieldError v-if="fieldErrors.length" :errors="fieldErrors" />
            </Field>
          </VeeField>
        </FieldGroup>
      </CardContent>

      <CardFooter class="justify-end pt-6">
        <Button type="submit" :disabled="readOnly || isSubmitting">
          <Spinner v-if="isSubmitting" data-icon="inline-start" />
          {{ t('settings.branding.save') }}
        </Button>
      </CardFooter>
    </form>
  </Card>
</template>

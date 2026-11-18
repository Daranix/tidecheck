<script setup lang="ts">
import type { AcceptableValue } from 'reka-ui'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import { Button } from '@/components/ui/button'
import { Field, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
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
import { SUPPORTED_ARCHITECTURES, type ImageArchitecture } from '@/schemas/constants'
import { createImportArchiveSchema } from '@/schemas/images'
import { useImagesStore } from '@/stores/images'

const open = defineModel<boolean>('open', { default: false })

const images = useImagesStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const validationSchema = computed(() => toZodTypedSchema(createImportArchiveSchema(t)))

const { handleSubmit, isSubmitting, resetForm, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    file: undefined as File | undefined,
    reference: '',
    architecture: 'amd64' as ImageArchitecture,
  },
  validateOnMount: false,
})

watch(open, (isOpen) => {
  if (!isOpen) {
    resetForm()
  }
})

function onFileChange(event: Event): void {
  const input = event.target as HTMLInputElement
  const selected = input.files?.[0]
  setFieldValue('file', selected, true)
}

function onArchChange(value: AcceptableValue): void {
  if (typeof value === 'string') {
    setFieldValue('architecture', value as ImageArchitecture, true)
  }
}

const submit = handleSubmit(
  async (formValues) => {
    if (!formValues.file) return
    try {
      await images.importArchive(
        formValues.file,
        formValues.reference ?? '',
        formValues.architecture,
      )
      toast.success(t('images.imported'))
      open.value = false
    } catch (cause) {
      toast.error(cause instanceof Error ? cause.message : t('images.importing'))
    }
  },
  ({ errors }) => {
    focusFirstInvalidField(formRef.value, errors)
  },
)
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-md">
      <SheetHeader>
        <SheetTitle>{{ t('images.importTitle') }}</SheetTitle>
        <SheetDescription>{{ t('images.importDescription') }}</SheetDescription>
      </SheetHeader>

      <form
        ref="formElement"
        novalidate
        class="flex flex-1 flex-col gap-5 px-4 pb-4"
        @submit="submit"
      >
        <FieldGroup>
          <VeeField v-slot="{ errors }" name="file">
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="archive-file">{{ t('images.archiveFile') }}</FieldLabel>
              <Input
                id="archive-file"
                name="file"
                type="file"
                accept=".tar,.tar.gz,.tgz"
                :aria-invalid="errors.length ? 'true' : 'false'"
                @change="onFileChange"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors }"
            name="reference"
            :validate-on-blur="true"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="archive-reference">{{ t('images.optionalReference') }}</FieldLabel>
              <Input
                id="archive-reference"
                v-bind="componentField"
                placeholder="app/offline:1.0"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ errors }" name="architecture">
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="archive-architecture">{{ t('images.architecture') }}</FieldLabel>
              <Select :model-value="values.architecture" @update:model-value="onArchChange">
                <SelectTrigger id="archive-architecture" class="w-full" :aria-label="t('images.architecture')">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem v-for="arch in SUPPORTED_ARCHITECTURES" :key="arch" :value="arch">
                      {{ arch }}
                    </SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>
        </FieldGroup>

        <SheetFooter class="mt-auto px-0">
          <Button type="button" variant="outline" @click="open = false">
            {{ t('common.cancel') }}
          </Button>
          <Button type="submit" :disabled="isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ isSubmitting ? t('images.importing') : t('images.importSubmit') }}
          </Button>
        </SheetFooter>
      </form>
    </SheetContent>
  </Sheet>
</template>

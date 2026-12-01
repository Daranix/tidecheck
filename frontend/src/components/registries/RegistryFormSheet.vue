<script setup lang="ts">
import { Eye, EyeOff } from '@lucide/vue'
import type { AcceptableValue } from 'reka-ui'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import type { RepositoryType, RepositoryView } from '@/api/types'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Field,
  FieldDescription,
  FieldError,
  FieldGroup,
  FieldLabel,
} from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import {
  InputGroup,
  InputGroupAddon,
  InputGroupButton,
  InputGroupInput,
} from '@/components/ui/input-group'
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
import { REPOSITORY_TYPES } from '@/schemas/constants'
import { createRepositorySchema } from '@/schemas/repositories'
import { useRepositoriesStore } from '@/stores/repositories'

const URL_PLACEHOLDER = 'https://registry.example.com'

const open = defineModel<boolean>('open', { default: false })

const { repository = null } = defineProps<{
  repository?: RepositoryView | null
}>()

const repositories = useRepositoriesStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const showCredential = shallowRef(false)
const isEditing = computed(() => repository !== null)
const availableTypes = computed<readonly RepositoryType[]>(() =>
  repositories.types.length ? repositories.types : REPOSITORY_TYPES,
)

const validationSchema = computed(() => toZodTypedSchema(createRepositorySchema(t)))

const { handleSubmit, isSubmitting, resetForm, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    name: '',
    url: '',
    repositoryType: 'GENERIC' as RepositoryType,
    credential: '',
    clearCredential: false,
  },
  validateOnMount: false,
})

watch(
  () => [open.value, repository] as const,
  ([isOpen, target]) => {
    if (!isOpen) return
    showCredential.value = false
    if (target) {
      resetForm({
        values: {
          name: target.name,
          url: target.url,
          repositoryType: target.repositoryType,
          credential: '',
          clearCredential: false,
        },
      })
    } else {
      resetForm({
        values: {
          name: '',
          url: '',
          repositoryType: 'GENERIC',
          credential: '',
          clearCredential: false,
        },
      })
    }
  },
)

const selectedRepositoryType = computed(() => values.repositoryType)
const clearCredential = computed(() => Boolean(values.clearCredential))
const providerHint = computed(() => t(`repositories.providerHints.${selectedRepositoryType.value}`))

function onTypeChange(value: AcceptableValue): void {
  if (typeof value === 'string') {
    setFieldValue('repositoryType', value as RepositoryType, true)
  }
}

function onClearCredentialChange(checked: boolean | 'indeterminate'): void {
  const clear = checked === true
  setFieldValue('clearCredential', clear)
  if (clear) {
    setFieldValue('credential', '')
  }
}

const submit = handleSubmit(
  async (formValues) => {
    try {
      if (repository) {
        await repositories.update(repository.id, {
          name: formValues.name,
          url: formValues.url,
          repositoryType: formValues.repositoryType,
          credential: formValues.clearCredential ? '' : formValues.credential,
          clearCredential: formValues.clearCredential,
        })
      } else {
        await repositories.create({
          name: formValues.name,
          url: formValues.url,
          repositoryType: formValues.repositoryType,
          credential: formValues.credential,
        })
      }
      toast.success(t('repositories.saved'))
      open.value = false
    } catch (cause) {
      toast.error(cause instanceof Error ? cause.message : t('common.errorPrefix'))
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
        <SheetTitle>
          {{ isEditing ? t('repositories.editTitle') : t('repositories.addTitle') }}
        </SheetTitle>
        <SheetDescription>
          {{ isEditing ? t('repositories.editDescription') : t('repositories.addDescription') }}
        </SheetDescription>
      </SheetHeader>

      <form
        ref="formElement"
        novalidate
        class="flex flex-1 flex-col gap-5 px-4 pb-4"
        @submit="submit"
      >
        <FieldGroup>
          <VeeField
            v-slot="{ componentField, errors }"
            name="name"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined" :data-disabled="isEditing || undefined">
              <FieldLabel for="repo-name">{{ t('repositories.name') }}</FieldLabel>
              <Input
                id="repo-name"
                v-bind="componentField"
                :disabled="isEditing"
                placeholder="production-ghcr"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ errors }" name="repositoryType">
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="repo-type">{{ t('repositories.type') }}</FieldLabel>
              <Select :model-value="selectedRepositoryType" @update:model-value="onTypeChange">
                <SelectTrigger id="repo-type" class="w-full" :aria-label="t('repositories.type')">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem v-for="kind in availableTypes" :key="kind" :value="kind">
                      {{ t(`repositories.types.${kind}`) }}
                    </SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors }"
            name="url"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="repo-url">{{ t('repositories.registryUrl') }}</FieldLabel>
              <Input
                id="repo-url"
                v-bind="componentField"
                type="url"
                :placeholder="URL_PLACEHOLDER"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldDescription class="font-mono text-xs">{{ providerHint }}</FieldDescription>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ componentField, errors }" name="credential">
            <Field
              :data-invalid="!!errors.length || undefined"
              :data-disabled="clearCredential || undefined"
            >
              <FieldLabel for="repo-credential">{{ t('repositories.credential') }}</FieldLabel>
              <InputGroup>
                <InputGroupInput
                  id="repo-credential"
                  v-bind="componentField"
                  :type="showCredential ? 'text' : 'password'"
                  autocomplete="off"
                  :disabled="clearCredential"
                  :placeholder="isEditing ? t('repositories.credentialEditPlaceholder') : ''"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <InputGroupAddon align="inline-end">
                  <InputGroupButton
                    type="button"
                    size="icon-xs"
                    :aria-pressed="showCredential"
                    :aria-label="showCredential ? t('common.hidePassword') : t('common.showPassword')"
                    @click="showCredential = !showCredential"
                  >
                    <EyeOff v-if="showCredential" aria-hidden="true" />
                    <Eye v-else aria-hidden="true" />
                  </InputGroupButton>
                </InputGroupAddon>
              </InputGroup>
              <FieldDescription>{{ t('repositories.credentialHint') }}</FieldDescription>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <Field v-if="isEditing && repository?.credentialFingerprint" orientation="horizontal">
            <Checkbox
              id="repo-clear-credential"
              :model-value="clearCredential"
              @update:model-value="onClearCredentialChange"
            />
            <FieldLabel for="repo-clear-credential" class="font-normal">
              {{ t('repositories.clearStoredCredential') }}
            </FieldLabel>
          </Field>
        </FieldGroup>

        <SheetFooter class="mt-auto px-0">
          <Button type="button" variant="outline" @click="open = false">
            {{ t('common.cancel') }}
          </Button>
          <Button type="submit" :disabled="isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ isEditing ? t('common.save') : t('repositories.add') }}
          </Button>
        </SheetFooter>
      </form>
    </SheetContent>
  </Sheet>
</template>

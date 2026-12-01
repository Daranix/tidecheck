<script setup lang="ts">
import { Eye, EyeOff } from '@lucide/vue'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import type { CodeRepositoryInput, CodeRepositoryView } from '@/api/types'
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
import { createCodeRepositorySchema } from '@/schemas/codeRepositories'
import { useCodeRepositoriesStore } from '@/stores/codeRepositories'

const GIT_URL_PLACEHOLDER = 'https://github.com/acme/service.git'
const DEFAULT_BRANCH = 'main'

const open = defineModel<boolean>('open', { default: false })

const { repository = null } = defineProps<{
  repository?: CodeRepositoryView | null
}>()

const codeRepositories = useCodeRepositoriesStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const showCredential = shallowRef(false)
const isEditing = computed(() => repository !== null)

const validationSchema = computed(() => toZodTypedSchema(createCodeRepositorySchema(t)))

const { handleSubmit, isSubmitting, resetForm, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    name: '',
    gitUrl: '',
    branch: DEFAULT_BRANCH,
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
          gitUrl: target.gitUrl,
          branch: target.branch || DEFAULT_BRANCH,
          credential: '',
          clearCredential: false,
        },
      })
    } else {
      resetForm({
        values: {
          name: '',
          gitUrl: '',
          branch: DEFAULT_BRANCH,
          credential: '',
          clearCredential: false,
        },
      })
    }
  },
)

const clearCredential = computed(() => Boolean(values.clearCredential))

function onClearCredentialChange(checked: boolean | 'indeterminate'): void {
  const clear = checked === true
  setFieldValue('clearCredential', clear)
  if (clear) {
    setFieldValue('credential', '')
  }
}

const submit = handleSubmit(
  async (formValues) => {
    const input: CodeRepositoryInput = {
      name: formValues.name,
      gitUrl: formValues.gitUrl,
      branch: formValues.branch,
      credential: formValues.clearCredential ? '' : formValues.credential,
      clearCredential: formValues.clearCredential,
    }
    try {
      if (repository) {
        await codeRepositories.update(repository.id, input)
      } else {
        await codeRepositories.create(input)
      }
      toast.success(t('codeRepositories.saved'))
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
          {{ isEditing ? t('codeRepositories.editTitle') : t('codeRepositories.addTitle') }}
        </SheetTitle>
        <SheetDescription>
          {{
            isEditing ? t('codeRepositories.editDescription') : t('codeRepositories.addDescription')
          }}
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
              <FieldLabel for="code-repo-name">{{ t('codeRepositories.name') }}</FieldLabel>
              <Input
                id="code-repo-name"
                v-bind="componentField"
                :disabled="isEditing"
                placeholder="checkout-service"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors }"
            name="gitUrl"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="code-repo-git-url">{{ t('codeRepositories.gitUrl') }}</FieldLabel>
              <Input
                id="code-repo-git-url"
                v-bind="componentField"
                :placeholder="GIT_URL_PLACEHOLDER"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldDescription class="font-mono text-xs">
                {{ t('codeRepositories.gitUrlHint') }}
              </FieldDescription>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors }"
            name="branch"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="code-repo-branch">{{ t('codeRepositories.branch') }}</FieldLabel>
              <Input
                id="code-repo-branch"
                v-bind="componentField"
                placeholder="main"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ componentField, errors }" name="credential">
            <Field
              :data-invalid="!!errors.length || undefined"
              :data-disabled="clearCredential || undefined"
            >
              <FieldLabel for="code-repo-credential">
                {{ t('codeRepositories.credential') }}
              </FieldLabel>
              <InputGroup>
                <InputGroupInput
                  id="code-repo-credential"
                  v-bind="componentField"
                  :type="showCredential ? 'text' : 'password'"
                  autocomplete="off"
                  :disabled="clearCredential"
                  :placeholder="
                    isEditing ? t('codeRepositories.credentialEditPlaceholder') : ''
                  "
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
              <FieldDescription>{{ t('codeRepositories.credentialHint') }}</FieldDescription>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <Field v-if="isEditing && repository?.credentialFingerprint" orientation="horizontal">
            <Checkbox
              id="code-repo-clear-credential"
              :model-value="clearCredential"
              @update:model-value="onClearCredentialChange"
            />
            <FieldLabel for="code-repo-clear-credential" class="font-normal">
              {{ t('codeRepositories.clearStoredCredential') }}
            </FieldLabel>
          </Field>
        </FieldGroup>

        <SheetFooter class="mt-auto px-0">
          <Button type="button" variant="outline" @click="open = false">
            {{ t('common.cancel') }}
          </Button>
          <Button type="submit" :disabled="isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ isEditing ? t('common.save') : t('codeRepositories.add') }}
          </Button>
        </SheetFooter>
      </form>
    </SheetContent>
  </Sheet>
</template>

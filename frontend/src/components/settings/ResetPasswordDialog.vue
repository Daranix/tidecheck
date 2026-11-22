<script setup lang="ts">
import { AlertCircle, Copy, Eye, EyeOff, RefreshCw } from '@lucide/vue'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import { ApiError } from '@/api/client'
import type { UserView } from '@/api/types'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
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
} from '@/components/ui/field'
import {
  InputGroup,
  InputGroupAddon,
  InputGroupButton,
  InputGroupInput,
} from '@/components/ui/input-group'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { createResetPasswordSchema } from '@/schemas/users'
import { useUsersStore } from '@/stores/users'

const PASSWORD_CHARSET = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%&*-_'

function generatePassword(length = 20): string {
  const buffer = new Uint32Array(length)
  globalThis.crypto.getRandomValues(buffer)
  let output = ''
  for (let i = 0; i < length; i++) {
    output += PASSWORD_CHARSET[buffer[i]! % PASSWORD_CHARSET.length]
  }
  return output
}

const open = defineModel<boolean>('open', { default: false })

const { user = null } = defineProps<{
  user?: UserView | null
}>()

const users = useUsersStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const formError = shallowRef<string | null>(null)
const showPassword = shallowRef(true)

const validationSchema = computed(() =>
  toZodTypedSchema(createResetPasswordSchema(t, user?.username)),
)

const { handleSubmit, isSubmitting, resetForm, setFieldError, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    password: '',
  },
  validateOnMount: false,
})

watch(
  () => [open.value, user?.id] as const,
  ([isOpen]) => {
    if (!isOpen) return
    formError.value = null
    showPassword.value = true
    resetForm({
      values: {
        password: generatePassword(20),
      },
    })
  },
)

function regeneratePassword(): void {
  setFieldValue('password', generatePassword(20), true)
}

async function copyPassword(): Promise<void> {
  const value = values.password ?? ''
  if (!value || !navigator.clipboard?.writeText) return
  try {
    await navigator.clipboard.writeText(value)
    toast.success(t('common.copied'))
  } catch {
    // Clipboard access may be blocked in non-HTTPS contexts.
  }
}

const submit = handleSubmit(
  async (formValues) => {
    if (!user) return
    formError.value = null
    try {
      await users.resetPassword(user.id, formValues.password)
      toast.success(t('users.resetPasswordSuccess', { username: user.username }))
      open.value = false
    } catch (cause) {
      if (cause instanceof ApiError) {
        if (cause.status === 409 && cause.message.toLowerCase().includes('own password')) {
          formError.value = t('users.errors.selfReset')
          return
        }
        if (cause.status === 400) {
          setFieldError('password', cause.message)
          return
        }
        formError.value = cause.message
        return
      }
      formError.value = cause instanceof Error ? cause.message : t('users.errors.resetFailed')
    }
  },
  ({ errors }) => {
    focusFirstInvalidField(formRef.value, errors)
  },
)
</script>

<template>
  <Dialog v-model:open="open">
    <DialogContent class="sm:max-w-md">
      <DialogHeader>
        <DialogTitle>
          {{ t('users.resetPasswordTitle', { username: user?.username ?? '' }) }}
        </DialogTitle>
        <DialogDescription>{{ t('users.resetPasswordDescription') }}</DialogDescription>
      </DialogHeader>

      <form ref="formElement" novalidate class="flex flex-col gap-5" @submit="submit">
        <Alert>
          <AlertCircle aria-hidden="true" />
          <AlertDescription>{{ t('users.resetPasswordHint') }}</AlertDescription>
        </Alert>

        <Alert v-if="formError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ formError }}</AlertDescription>
        </Alert>

        <FieldGroup>
          <VeeField
            v-slot="{ componentField, errors }"
            name="password"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="reset-user-password">{{ t('users.password') }}</FieldLabel>
              <InputGroup>
                <InputGroupInput
                  id="reset-user-password"
                  v-bind="componentField"
                  class="font-mono"
                  :type="showPassword ? 'text' : 'password'"
                  autocomplete="new-password"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <InputGroupAddon align="inline-end">
                  <InputGroupButton
                    type="button"
                    size="icon-xs"
                    :aria-pressed="showPassword"
                    :aria-label="showPassword ? t('common.hidePassword') : t('common.showPassword')"
                    @click="showPassword = !showPassword"
                  >
                    <EyeOff v-if="showPassword" aria-hidden="true" />
                    <Eye v-else aria-hidden="true" />
                  </InputGroupButton>
                </InputGroupAddon>
              </InputGroup>
              <div class="flex flex-wrap items-center gap-2 pt-1">
                <Button type="button" variant="outline" size="sm" @click="regeneratePassword">
                  <RefreshCw data-icon="inline-start" aria-hidden="true" />
                  {{ t('users.generate') }}
                </Button>
                <Button type="button" variant="outline" size="sm" @click="copyPassword">
                  <Copy data-icon="inline-start" aria-hidden="true" />
                  {{ t('users.copy') }}
                </Button>
              </div>
              <FieldDescription>{{ t('users.passwordHint') }}</FieldDescription>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>
        </FieldGroup>

        <DialogFooter>
          <Button type="button" variant="outline" @click="open = false">
            {{ t('common.cancel') }}
          </Button>
          <Button type="submit" :disabled="isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ t('users.resetPassword') }}
          </Button>
        </DialogFooter>
      </form>
    </DialogContent>
  </Dialog>
</template>

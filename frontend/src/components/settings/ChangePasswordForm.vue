<script setup lang="ts">
import { AlertCircle, Eye, EyeOff, KeyRound } from '@lucide/vue'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef } from 'vue'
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
import {
  InputGroup,
  InputGroupAddon,
  InputGroupButton,
  InputGroupInput,
} from '@/components/ui/input-group'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { createChangePasswordSchema } from '@/schemas/auth'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const formError = shallowRef<string | null>(null)
const showCurrent = shallowRef(false)
const showNew = shallowRef(false)
const showConfirm = shallowRef(false)

const validationSchema = computed(() =>
  toZodTypedSchema(createChangePasswordSchema(t, auth.username)),
)

const { handleSubmit, isSubmitting, resetForm, setFieldError } = useForm({
  validationSchema,
  initialValues: {
    currentPassword: '',
    newPassword: '',
    confirmPassword: '',
  },
  validateOnMount: false,
})

function localizePolicyReason(reason: string): string {
  const normalized = reason.toLowerCase()
  if (normalized.includes('blank')) return t('account.errors.passwordBlank')
  if (normalized.includes('too short')) return t('account.errors.passwordTooShort')
  if (normalized.includes('too long')) return t('account.errors.passwordTooLong')
  if (normalized.includes('username')) return t('account.errors.passwordEqualsUsername')
  if (normalized.includes('current password')) return t('account.errors.passwordUnchanged')
  return reason
}

const submit = handleSubmit(
  async (values) => {
    formError.value = null
    try {
      await auth.changePassword(values.currentPassword, values.newPassword)
      resetForm()
      showCurrent.value = false
      showNew.value = false
      showConfirm.value = false
      toast.success(t('account.changed'))
    } catch (cause) {
      if (cause instanceof ApiError) {
        if (cause.status === 401) {
          setFieldError('currentPassword', t('account.errors.currentIncorrect'))
          return
        }
        if (cause.status === 400) {
          setFieldError('newPassword', localizePolicyReason(cause.message))
          return
        }
        if (cause.status === 409) {
          formError.value = t('account.errors.noLocalPassword')
          return
        }
        formError.value = cause.message
        return
      }
      formError.value = cause instanceof Error ? cause.message : t('account.errors.failed')
    }
  },
  ({ errors }) => {
    focusFirstInvalidField(formRef.value, errors)
  },
)
</script>

<template>
  <Card>
    <CardHeader>
      <CardTitle class="flex items-center gap-2">
        <KeyRound class="size-4 text-muted-foreground" aria-hidden="true" />
        {{ t('account.changePassword') }}
      </CardTitle>
      <CardDescription>{{ t('account.changePasswordDescription') }}</CardDescription>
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
            v-slot="{ componentField, errors }"
            name="currentPassword"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="account-current-password">{{ t('account.currentPassword') }}</FieldLabel>
              <InputGroup>
                <InputGroupInput
                  id="account-current-password"
                  v-bind="componentField"
                  :type="showCurrent ? 'text' : 'password'"
                  autocomplete="current-password"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <InputGroupAddon align="inline-end">
                  <InputGroupButton
                    type="button"
                    size="icon-xs"
                    :aria-pressed="showCurrent"
                    :aria-label="showCurrent ? t('common.hidePassword') : t('common.showPassword')"
                    @click="showCurrent = !showCurrent"
                  >
                    <EyeOff v-if="showCurrent" aria-hidden="true" />
                    <Eye v-else aria-hidden="true" />
                  </InputGroupButton>
                </InputGroupAddon>
              </InputGroup>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors }"
            name="newPassword"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="account-new-password">{{ t('account.newPassword') }}</FieldLabel>
              <InputGroup>
                <InputGroupInput
                  id="account-new-password"
                  v-bind="componentField"
                  :type="showNew ? 'text' : 'password'"
                  autocomplete="new-password"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <InputGroupAddon align="inline-end">
                  <InputGroupButton
                    type="button"
                    size="icon-xs"
                    :aria-pressed="showNew"
                    :aria-label="showNew ? t('common.hidePassword') : t('common.showPassword')"
                    @click="showNew = !showNew"
                  >
                    <EyeOff v-if="showNew" aria-hidden="true" />
                    <Eye v-else aria-hidden="true" />
                  </InputGroupButton>
                </InputGroupAddon>
              </InputGroup>
              <FieldDescription>{{ t('account.passwordPolicyHint') }}</FieldDescription>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors }"
            name="confirmPassword"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="account-confirm-password">{{ t('account.confirmPassword') }}</FieldLabel>
              <InputGroup>
                <InputGroupInput
                  id="account-confirm-password"
                  v-bind="componentField"
                  :type="showConfirm ? 'text' : 'password'"
                  autocomplete="new-password"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <InputGroupAddon align="inline-end">
                  <InputGroupButton
                    type="button"
                    size="icon-xs"
                    :aria-pressed="showConfirm"
                    :aria-label="showConfirm ? t('common.hidePassword') : t('common.showPassword')"
                    @click="showConfirm = !showConfirm"
                  >
                    <EyeOff v-if="showConfirm" aria-hidden="true" />
                    <Eye v-else aria-hidden="true" />
                  </InputGroupButton>
                </InputGroupAddon>
              </InputGroup>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>
        </FieldGroup>

        <p class="text-xs text-muted-foreground">{{ t('account.signOutOtherSessions') }}</p>
      </CardContent>

      <CardFooter class="justify-end pt-6">
        <Button type="submit" :disabled="isSubmitting">
          <Spinner v-if="isSubmitting" data-icon="inline-start" />
          {{ isSubmitting ? t('account.submitting') : t('account.submit') }}
        </Button>
      </CardFooter>
    </form>
  </Card>
</template>

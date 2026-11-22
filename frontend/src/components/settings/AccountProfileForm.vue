<script setup lang="ts">
import { AlertCircle, UserPen } from '@lucide/vue'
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
  FieldError,
  FieldGroup,
  FieldLabel,
} from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { createProfileSchema } from '@/schemas/auth'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const formError = shallowRef<string | null>(null)

const validationSchema = computed(() => toZodTypedSchema(createProfileSchema(t)))

const { handleSubmit, isSubmitting, resetForm, setFieldError } = useForm({
  validationSchema,
  initialValues: {
    displayName: auth.displayName ?? '',
    email: auth.email ?? '',
  },
  validateOnMount: false,
})

watch(
  () => [auth.displayName ?? '', auth.email ?? ''] as const,
  ([displayName, email]) => {
    resetForm({
      values: {
        displayName,
        email,
      },
    })
  },
)

const submit = handleSubmit(
  async (values) => {
    formError.value = null
    const displayName = values.displayName.trim()
    const email = values.email.trim()
    try {
      await auth.updateProfile({
        displayName: displayName || null,
        email: email || null,
      })
      toast.success(t('account.profileSaved'))
    } catch (cause) {
      if (cause instanceof ApiError) {
        if (cause.status === 409) {
          setFieldError('email', t('account.errors.emailTaken'))
          return
        }
        if (cause.status === 400) {
          if (cause.fields?.displayName || cause.message.toLowerCase().includes('display name')) {
            setFieldError('displayName', t('account.errors.displayNameTooLong'))
            return
          }
          if (cause.fields?.email || cause.message.toLowerCase().includes('email')) {
            setFieldError('email', t('account.errors.emailInvalid'))
            return
          }
        }
        formError.value = cause.message
        return
      }
      formError.value =
        cause instanceof Error ? cause.message : t('account.errors.profileSaveFailed')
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
      <CardTitle id="account-profile-heading" class="flex items-center gap-2">
        <UserPen class="size-4 text-muted-foreground" aria-hidden="true" />
        {{ t('account.editProfileTitle') }}
      </CardTitle>
      <CardDescription>{{ t('account.editProfileDescription') }}</CardDescription>
    </CardHeader>

    <form
      ref="formElement"
      aria-labelledby="account-profile-heading"
      novalidate
      @submit="submit"
    >
      <CardContent class="flex flex-col gap-5">
        <Alert v-if="formError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ formError }}</AlertDescription>
        </Alert>

        <FieldGroup>
          <VeeField
            v-slot="{ componentField, errors }"
            name="displayName"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="account-display-name">{{ t('account.displayName') }}</FieldLabel>
              <Input
                id="account-display-name"
                v-bind="componentField"
                type="text"
                maxlength="128"
                autocomplete="name"
                :placeholder="t('account.displayNamePlaceholder')"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField
            v-slot="{ componentField, errors }"
            name="email"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="account-email">{{ t('account.email') }}</FieldLabel>
              <Input
                id="account-email"
                v-bind="componentField"
                type="email"
                maxlength="320"
                autocomplete="email"
                autocorrect="off"
                autocapitalize="none"
                spellcheck="false"
                :placeholder="t('account.emailPlaceholder')"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>
        </FieldGroup>
      </CardContent>

      <CardFooter class="justify-end pt-6">
        <Button type="submit" :disabled="isSubmitting">
          <Spinner v-if="isSubmitting" data-icon="inline-start" />
          {{ isSubmitting ? t('account.savingProfile') : t('account.saveProfile') }}
        </Button>
      </CardFooter>
    </form>
  </Card>
</template>

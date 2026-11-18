<script setup lang="ts">
import { AlertCircle, Eye, EyeOff, ScanSearch } from '@lucide/vue'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import { ApiError } from '@/api/client'
import LocaleSelector from '@/components/shared/LocaleSelector.vue'
import ThemeToggle from '@/components/shared/ThemeToggle.vue'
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
import { Field, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field'
import { Input } from '@/components/ui/input'
import {
  InputGroup,
  InputGroupAddon,
  InputGroupButton,
  InputGroupInput,
} from '@/components/ui/input-group'
import { Spinner } from '@/components/ui/spinner'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { createLoginSchema } from '@/schemas/auth'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const showPassword = shallowRef(false)
const authError = shallowRef<string | null>(null)

const sessionExpired = computed(() => route.query.expired === '1')
const validationSchema = computed(() => toZodTypedSchema(createLoginSchema(t)))

const { handleSubmit, isSubmitting } = useForm({
  validationSchema,
  initialValues: {
    username: '',
    password: '',
  },
  validateOnMount: false,
})

function resolveSafeRedirect(): string {
  const raw = route.query.redirect
  if (typeof raw === 'string' && raw.startsWith('/') && !raw.startsWith('//')) {
    return raw
  }
  return '/'
}

const submit = handleSubmit(
  async (values) => {
    authError.value = null
    try {
      await auth.login(values.username, values.password)
      await router.push(resolveSafeRedirect())
    } catch (error) {
      const messageKey =
        error instanceof ApiError && error.status === 401
          ? 'auth.invalidCredentials'
          : 'auth.signInFailed'
      const message = t(messageKey)
      authError.value = message
      toast.error(message)
    }
  },
  ({ errors }) => {
    focusFirstInvalidField(formRef.value, errors)
  },
)
</script>

<template>
  <div class="relative flex min-h-full flex-col items-center justify-center bg-background px-4 py-12">
    <div class="absolute top-4 right-4 flex items-center gap-2">
      <div class="w-32">
        <ThemeToggle />
      </div>
      <div class="w-32">
        <LocaleSelector />
      </div>
    </div>

    <Card class="w-full max-w-sm">
      <CardHeader class="gap-2">
        <div class="flex items-center gap-2.5">
          <div class="flex size-9 items-center justify-center rounded-md bg-primary/15 text-primary">
            <ScanSearch class="size-5" aria-hidden="true" />
          </div>
          <span class="text-sm font-semibold tracking-wide text-primary">{{ t('app.name') }}</span>
        </div>
        <CardTitle class="text-xl">{{ t('auth.title') }}</CardTitle>
        <CardDescription>{{ t('auth.subtitle') }}</CardDescription>
      </CardHeader>

      <CardContent class="flex flex-col gap-4">
        <Alert v-if="sessionExpired && !authError">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('auth.sessionExpired') }}</AlertTitle>
        </Alert>

        <Alert v-if="authError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ authError }}</AlertDescription>
        </Alert>

        <form ref="formElement" novalidate class="flex flex-col gap-5" @submit="submit">
          <FieldGroup>
            <VeeField
              v-slot="{ componentField, errors }"
              name="username"
              :validate-on-blur="true"
              :validate-on-change="false"
              :validate-on-input="false"
            >
              <Field :data-invalid="!!errors.length || undefined">
                <FieldLabel for="username">{{ t('auth.username') }}</FieldLabel>
                <Input
                  id="username"
                  v-bind="componentField"
                  autocomplete="username"
                  autocapitalize="none"
                  autocorrect="off"
                  spellcheck="false"
                  enterkeyhint="next"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <FieldError v-if="errors.length" :errors="errors" />
              </Field>
            </VeeField>

            <VeeField
              v-slot="{ componentField, errors }"
              name="password"
              :validate-on-blur="true"
              :validate-on-change="false"
              :validate-on-input="false"
            >
              <Field :data-invalid="!!errors.length || undefined">
                <FieldLabel for="password">{{ t('auth.password') }}</FieldLabel>
                <InputGroup>
                  <InputGroupInput
                    id="password"
                    v-bind="componentField"
                    :type="showPassword ? 'text' : 'password'"
                    autocomplete="current-password"
                    enterkeyhint="done"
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
                <FieldError v-if="errors.length" :errors="errors" />
              </Field>
            </VeeField>
          </FieldGroup>

          <Button type="submit" class="w-full" :disabled="isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ isSubmitting ? t('auth.signingIn') : t('auth.signIn') }}
          </Button>
        </form>
      </CardContent>

      <CardFooter>
        <p class="text-xs text-muted-foreground">
          {{ t('auth.secureConsoleHint') }}
        </p>
      </CardFooter>
    </Card>
  </div>
</template>

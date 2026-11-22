<script setup lang="ts">
import { AlertCircle, Eye, EyeOff } from '@lucide/vue'
import type { AcceptableValue } from 'reka-ui'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import { ApiError } from '@/api/client'
import type { Role, UserStatus, UserView } from '@/api/types'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Button } from '@/components/ui/button'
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
import { createUserFormSchema } from '@/schemas/users'
import { useAuthStore } from '@/stores/auth'
import { useUsersStore } from '@/stores/users'

const ROLES: readonly Role[] = ['ADMIN', 'MEMBER']
const STATUSES: readonly UserStatus[] = ['ACTIVE', 'DISABLED']

const open = defineModel<boolean>('open', { default: false })

const { user = null } = defineProps<{
  user?: UserView | null
}>()

const auth = useAuthStore()
const users = useUsersStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const formError = shallowRef<string | null>(null)
const showPassword = shallowRef(false)

const isEditing = computed(() => user !== null)
const isSelf = computed(() => Boolean(user && auth.username && user.username === auth.username))

const validationSchema = computed(() =>
  toZodTypedSchema(createUserFormSchema(t, isEditing.value)),
)

const { handleSubmit, isSubmitting, resetForm, setFieldError, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    username: '',
    email: '',
    role: 'MEMBER' as Role,
    status: 'ACTIVE' as UserStatus,
    password: '',
  },
  validateOnMount: false,
})

watch(
  () => [open.value, user] as const,
  ([isOpen, target]) => {
    if (!isOpen) return
    formError.value = null
    showPassword.value = false
    if (target) {
      resetForm({
        values: {
          username: target.username,
          email: target.email ?? '',
          role: target.role,
          status: target.status,
          password: '',
        },
      })
    } else {
      resetForm({
        values: {
          username: '',
          email: '',
          role: 'MEMBER',
          status: 'ACTIVE',
          password: '',
        },
      })
    }
  },
)

const selectedRole = computed(() => values.role ?? 'MEMBER')
const selectedStatus = computed(() => values.status ?? 'ACTIVE')

function onRoleChange(value: AcceptableValue): void {
  if (value === 'ADMIN' || value === 'MEMBER') {
    setFieldValue('role', value, true)
  }
}

function onStatusChange(value: AcceptableValue): void {
  if (value === 'ACTIVE' || value === 'DISABLED') {
    setFieldValue('status', value, true)
  }
}

function localizePolicyReason(reason: string): string {
  const normalized = reason.toLowerCase()
  if (normalized.includes('blank')) return t('users.errors.passwordBlank')
  if (normalized.includes('too short')) return t('users.errors.passwordTooShort')
  if (normalized.includes('too long')) return t('users.errors.passwordTooLong')
  if (normalized.includes('username')) return t('users.errors.passwordEqualsUsername')
  return reason
}

const submit = handleSubmit(
  async (formValues) => {
    formError.value = null
    try {
      const normalizedEmail = formValues.email.trim()
      if (user) {
        await users.update(user.id, {
          email: normalizedEmail || null,
          role: formValues.role,
          status: formValues.status,
        })
        toast.success(t('users.updated'))
      } else {
        await users.create({
          username: formValues.username.trim(),
          email: normalizedEmail || null,
          role: formValues.role,
          password: formValues.password,
        })
        toast.success(t('users.created'))
      }
      open.value = false
    } catch (cause) {
      if (cause instanceof ApiError) {
        const msg = cause.message.toLowerCase()
        if (cause.status === 409) {
          if (msg.includes('username')) {
            setFieldError('username', t('users.errors.usernameTaken'))
            return
          }
          if (msg.includes('email')) {
            setFieldError('email', t('users.errors.emailTaken'))
            return
          }
          if (msg.includes('last administrator')) {
            formError.value = t('users.errors.lastAdmin')
            return
          }
          if (msg.includes('modify your own')) {
            formError.value = t('users.errors.selfModify')
            return
          }
        }
        if (cause.status === 400 && msg.includes('password')) {
          setFieldError('password', localizePolicyReason(cause.message))
          return
        }
        if (cause.status === 400 && msg.includes('email')) {
          setFieldError('email', t('users.errors.emailInvalid'))
          return
        }
        formError.value = cause.message
        return
      }
      formError.value = cause instanceof Error ? cause.message : t('users.errors.saveFailed')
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
          {{ isEditing ? t('users.editTitle') : t('users.createTitle') }}
        </SheetTitle>
        <SheetDescription>
          {{ isEditing ? t('users.editDescription') : t('users.createDescription') }}
        </SheetDescription>
      </SheetHeader>

      <form
        ref="formElement"
        novalidate
        class="flex flex-1 flex-col gap-5 px-4 pb-4"
        @submit="submit"
      >
        <Alert v-if="formError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ formError }}</AlertDescription>
        </Alert>

        <FieldGroup>
          <VeeField
            v-slot="{ componentField, errors }"
            name="username"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined" :data-disabled="isEditing || undefined">
              <FieldLabel for="user-username">{{ t('users.username') }}</FieldLabel>
              <Input
                id="user-username"
                v-bind="componentField"
                :disabled="isEditing"
                placeholder="ada"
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
            name="email"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="user-email">{{ t('users.email') }}</FieldLabel>
              <Input
                id="user-email"
                v-bind="componentField"
                type="email"
                :placeholder="t('users.emailPlaceholder')"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ errors }" name="role">
            <Field :data-invalid="!!errors.length || undefined" :data-disabled="isSelf || undefined">
              <FieldLabel for="user-role">{{ t('users.role') }}</FieldLabel>
              <Select
                :model-value="selectedRole"
                :disabled="isSelf"
                @update:model-value="onRoleChange"
              >
                <SelectTrigger id="user-role" class="w-full" :aria-label="t('users.role')">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem v-for="option in ROLES" :key="option" :value="option">
                      {{ t(`users.roles.${option}`) }}
                    </SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField v-if="isEditing" v-slot="{ errors }" name="status">
            <Field :data-invalid="!!errors.length || undefined" :data-disabled="isSelf || undefined">
              <FieldLabel for="user-status">{{ t('users.status') }}</FieldLabel>
              <Select
                :model-value="selectedStatus"
                :disabled="isSelf"
                @update:model-value="onStatusChange"
              >
                <SelectTrigger id="user-status" class="w-full" :aria-label="t('users.status')">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem v-for="option in STATUSES" :key="option" :value="option">
                      {{ t(`users.statuses.${option}`) }}
                    </SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField
            v-if="!isEditing"
            v-slot="{ componentField, errors }"
            name="password"
            :validate-on-blur="true"
            :validate-on-change="false"
            :validate-on-input="false"
          >
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="user-password">{{ t('users.password') }}</FieldLabel>
              <InputGroup>
                <InputGroupInput
                  id="user-password"
                  v-bind="componentField"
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
              <FieldDescription>{{ t('users.passwordHint') }}</FieldDescription>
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
            {{ isEditing ? t('common.save') : t('users.newUser') }}
          </Button>
        </SheetFooter>
      </form>
    </SheetContent>
  </Sheet>
</template>

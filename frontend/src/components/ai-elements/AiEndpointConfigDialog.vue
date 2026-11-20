<script setup lang="ts">
import { Eye, EyeOff, RotateCcw } from '@lucide/vue'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import { z } from 'zod'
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
import { Input } from '@/components/ui/input'
import {
  InputGroup,
  InputGroupAddon,
  InputGroupButton,
  InputGroupInput,
} from '@/components/ui/input-group'
import { Switch } from '@/components/ui/switch'
import { useTidecheckI18n } from '@/i18n'
import { BUILTIN_LOCAL_MODEL_ID, type AiEndpointConfig } from '@/lib/ai/types'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'

const open = defineModel<boolean>('open', { default: false })

const { config } = defineProps<{
  config: AiEndpointConfig
}>()

const emit = defineEmits<{
  save: [next: AiEndpointConfig]
}>()

const { t } = useTidecheckI18n()
const showApiKey = shallowRef(false)
const formRef = useTemplateRef<HTMLFormElement>('formElement')

const schema = computed(() =>
  toZodTypedSchema(
    z.object({
      endpoint: z
        .string()
        .trim()
        .refine(
          (value) => value === '' || /^https?:\/\/.+/.test(value),
          t('aiChat.endpointInvalid'),
        ),
      apiKey: z.string().trim(),
      modelId: z.string().trim().min(1),
      requireConfirmation: z.boolean(),
    }),
  ),
)

const { handleSubmit, resetForm, setFieldValue, values } = useForm({
  validationSchema: schema,
  initialValues: {
    endpoint: config.endpoint,
    apiKey: config.apiKey,
    modelId: config.modelId,
    requireConfirmation: config.requireConfirmation,
  },
  validateOnMount: false,
})

watch(
  () => open.value,
  (isOpen) => {
    if (!isOpen) return
    showApiKey.value = false
    resetForm({
      values: {
        endpoint: config.endpoint,
        apiKey: config.apiKey,
        modelId: config.modelId,
        requireConfirmation: config.requireConfirmation,
      },
    })
  },
)

function resetToBuiltIn(): void {
  setFieldValue('endpoint', '')
  setFieldValue('apiKey', '')
  setFieldValue('modelId', BUILTIN_LOCAL_MODEL_ID)
}

const submit = handleSubmit(
  (formValues) => {
    emit('save', {
      endpoint: formValues.endpoint.trim(),
      apiKey: formValues.apiKey.trim(),
      modelId: formValues.modelId.trim() || BUILTIN_LOCAL_MODEL_ID,
      reasoningEffort: config.reasoningEffort,
      requireConfirmation: formValues.requireConfirmation,
    })
    toast.success(t('aiChat.configSaved'))
    open.value = false
  },
  ({ errors }) => {
    focusFirstInvalidField(formRef.value, errors)
  },
)
</script>

<template>
  <Dialog v-model:open="open">
    <DialogContent class="sm:max-w-lg">
      <DialogHeader>
        <DialogTitle>{{ t('aiChat.configTitle') }}</DialogTitle>
        <DialogDescription>{{ t('aiChat.configDescription') }}</DialogDescription>
      </DialogHeader>

      <form ref="formElement" novalidate class="flex flex-col gap-5" @submit="submit">
        <FieldGroup>
          <VeeField v-slot="{ componentField, errors }" name="endpoint">
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="ai-endpoint-url">{{ t('aiChat.endpointLabel') }}</FieldLabel>
              <Input
                id="ai-endpoint-url"
                v-bind="componentField"
                type="url"
                :placeholder="t('aiChat.endpointPlaceholder')"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldDescription>{{ t('aiChat.endpointHint') }}</FieldDescription>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ componentField, errors }" name="apiKey">
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="ai-api-key">{{ t('aiChat.apiKeyLabel') }}</FieldLabel>
              <InputGroup>
                <InputGroupInput
                  id="ai-api-key"
                  v-bind="componentField"
                  :type="showApiKey ? 'text' : 'password'"
                  :placeholder="t('aiChat.apiKeyPlaceholder')"
                  autocomplete="off"
                  autocapitalize="none"
                  autocorrect="off"
                  spellcheck="false"
                />
                <InputGroupAddon align="inline-end">
                  <InputGroupButton
                    type="button"
                    size="icon-xs"
                    :aria-pressed="showApiKey"
                    :aria-label="showApiKey ? t('common.hidePassword') : t('common.showPassword')"
                    @click="showApiKey = !showApiKey"
                  >
                    <EyeOff v-if="showApiKey" aria-hidden="true" />
                    <Eye v-else aria-hidden="true" />
                  </InputGroupButton>
                </InputGroupAddon>
              </InputGroup>
              <FieldDescription>{{ t('aiChat.apiKeyHint') }}</FieldDescription>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <VeeField v-slot="{ componentField, errors }" name="modelId">
            <Field :data-invalid="!!errors.length || undefined">
              <FieldLabel for="ai-model-id">{{ t('aiChat.modelIdLabel') }}</FieldLabel>
              <Input
                id="ai-model-id"
                v-bind="componentField"
                class="font-mono"
                :placeholder="t('aiChat.modelIdPlaceholder')"
                autocapitalize="none"
                autocorrect="off"
                spellcheck="false"
                :aria-invalid="errors.length ? 'true' : 'false'"
              />
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <Field orientation="horizontal">
            <Switch
              id="ai-require-confirmation"
              :model-value="Boolean(values.requireConfirmation)"
              @update:model-value="setFieldValue('requireConfirmation', $event)"
            />
            <FieldLabel for="ai-require-confirmation" class="font-normal">
              {{ t('aiChat.requireConfirmationLabel') }}
            </FieldLabel>
          </Field>
        </FieldGroup>

        <DialogFooter class="flex-wrap justify-between gap-2 pt-2">
          <Button type="button" variant="ghost" size="sm" @click="resetToBuiltIn">
            <RotateCcw data-icon="inline-start" aria-hidden="true" />
            {{ t('aiChat.resetEndpoint') }}
          </Button>
          <div class="flex items-center gap-2">
            <Button type="button" variant="outline" @click="open = false">
              {{ t('common.cancel') }}
            </Button>
            <Button type="submit">
              {{ t('aiChat.saveConfig') }}
            </Button>
          </div>
        </DialogFooter>
      </form>
    </DialogContent>
  </Dialog>
</template>

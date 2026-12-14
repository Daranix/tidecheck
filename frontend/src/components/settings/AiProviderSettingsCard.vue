<script setup lang="ts">
import {
  AlertCircle,
  BotMessageSquare,
  CheckCircle2,
  Eye,
  EyeOff,
  PlugZap,
  Sparkles,
  XCircle,
} from '@lucide/vue'
import type { AcceptableValue } from 'reka-ui'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, nextTick, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import { ApiError } from '@/api/client'
import type { AiProviderMode, AiProviderTestResultView, ReasoningEffort } from '@/api/types'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card'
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
import { Spinner } from '@/components/ui/spinner'
import { Switch } from '@/components/ui/switch'
import { useTidecheckI18n } from '@/i18n'
import { focusFirstInvalidField, toZodTypedSchema } from '@/lib/zod-schema'
import { createAiSettingsSchema } from '@/schemas/settings'
import { useSettingsStore } from '@/stores/settings'

const PROVIDER_MODES: readonly AiProviderMode[] = ['none', 'openai-compatible']
const EFFORTS: readonly ReasoningEffort[] = ['low', 'medium', 'high']
const SUBQ_SAVANT_ENDPOINT = 'https://api.subq.ai/v1'
const SUBQ_SAVANT_MODEL_ID = 'subq-savant-latest'

const MODE_LABEL_KEYS: Record<AiProviderMode, 'none' | 'openaiCompatible'> = {
  none: 'none',
  'openai-compatible': 'openaiCompatible',
}

const EFFORT_LABEL_KEYS: Record<ReasoningEffort, 'effortLow' | 'effortMedium' | 'effortHigh'> = {
  low: 'effortLow',
  medium: 'effortMedium',
  high: 'effortHigh',
}

const settings = useSettingsStore()
const { t } = useTidecheckI18n()

const formRef = useTemplateRef<HTMLFormElement>('formElement')
const formError = shallowRef<string | null>(null)
const showApiKey = shallowRef(false)
const testing = shallowRef(false)
const testResult = shallowRef<AiProviderTestResultView | null>(null)

const readOnly = computed(() => !settings.isAdmin)
const validationSchema = computed(() => toZodTypedSchema(createAiSettingsSchema(t)))

const { handleSubmit, isSubmitting, resetForm, setFieldError, setFieldValue, values } = useForm({
  validationSchema,
  initialValues: {
    mode: settings.data.ai.mode,
    endpoint: settings.data.ai.endpoint,
    modelId: settings.data.ai.modelId,
    apiKey: '',
    clearApiKey: false,
    reasoningEffort: settings.data.ai.reasoningEffort,
    requireConfirmation: settings.data.ai.requireConfirmation,
  },
  validateOnMount: false,
})

watch(
  () => settings.data.ai,
  (ai) => {
    resetForm({
      values: {
        mode: ai.mode,
        endpoint: ai.endpoint,
        modelId: ai.modelId,
        apiKey: '',
        clearApiKey: false,
        reasoningEffort: ai.reasoningEffort,
        requireConfirmation: ai.requireConfirmation,
      },
    })
  },
  { deep: true },
)

const isOpenAiCompatible = computed(() => values.mode === 'openai-compatible')
const isEnabled = computed(() => values.mode !== 'none')
const clearApiKeyChecked = computed(() => Boolean(values.clearApiKey))

function onModeChange(value: AcceptableValue): void {
  if (readOnly.value) return
  if (value === 'none' || value === 'openai-compatible') {
    setFieldValue('mode', value, true)
    testResult.value = null
  }
}

async function applySubqSavantPreset(): Promise<void> {
  if (readOnly.value) return
  setFieldValue('mode', 'openai-compatible', true)
  await nextTick()
  setFieldValue('endpoint', SUBQ_SAVANT_ENDPOINT, false)
  setFieldValue('modelId', SUBQ_SAVANT_MODEL_ID, false)
  testResult.value = null
}

function onEffortChange(value: AcceptableValue): void {
  if (readOnly.value) return
  if (value === 'low' || value === 'medium' || value === 'high') {
    setFieldValue('reasoningEffort', value, true)
  }
}

function onClearKeyChange(checked: boolean | 'indeterminate'): void {
  if (readOnly.value) return
  const clear = checked === true
  setFieldValue('clearApiKey', clear)
  if (clear) {
    setFieldValue('apiKey', '')
  }
}

function onConfirmationChange(checked: boolean): void {
  if (readOnly.value) return
  setFieldValue('requireConfirmation', checked)
}

async function runConnectionTest(): Promise<void> {
  if (readOnly.value || testing.value || !isOpenAiCompatible.value) return
  testing.value = true
  testResult.value = null
  formError.value = null
  try {
    testResult.value = await settings.testProvider({
      mode: values.mode,
      endpoint: values.endpoint?.trim() ?? '',
      modelId: values.modelId?.trim() ?? '',
      ...(values.apiKey?.trim() ? { apiKey: values.apiKey.trim() } : {}),
      clearApiKey: Boolean(values.clearApiKey),
      reasoningEffort: values.reasoningEffort,
      requireConfirmation: Boolean(values.requireConfirmation),
    })
  } catch (cause) {
    testResult.value = {
      ok: false,
      error: cause instanceof Error ? cause.message : t('settings.saveFailed'),
    }
  } finally {
    testing.value = false
  }
}

const submit = handleSubmit(
  async (formValues) => {
    if (readOnly.value) return
    formError.value = null
    try {
      await settings.updateAi({
        mode: formValues.mode,
        endpoint: formValues.endpoint.trim(),
        modelId: formValues.modelId.trim(),
        ...(formValues.apiKey.trim() ? { apiKey: formValues.apiKey.trim() } : {}),
        clearApiKey: formValues.clearApiKey,
        reasoningEffort: formValues.reasoningEffort,
        requireConfirmation: formValues.requireConfirmation,
      })
      showApiKey.value = false
      testResult.value = null
      toast.success(t('settings.saved'))
    } catch (cause) {
      if (cause instanceof ApiError && cause.fields) {
        for (const [field, msg] of Object.entries(cause.fields)) {
          if (
            field === 'endpoint'
            || field === 'modelId'
            || field === 'mode'
            || field === 'apiKey'
            || field === 'reasoningEffort'
          ) {
            setFieldError(field, msg)
          }
        }
        return
      }
      formError.value = cause instanceof Error ? cause.message : t('settings.saveFailed')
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
        <BotMessageSquare class="size-4 text-muted-foreground" aria-hidden="true" />
        {{ t('settings.ai.title') }}
      </CardTitle>
      <CardDescription>{{ t('settings.ai.description') }}</CardDescription>
    </CardHeader>

    <form ref="formElement" novalidate @submit="submit">
      <CardContent class="flex flex-col gap-5">
        <Alert v-if="formError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ formError }}</AlertDescription>
        </Alert>

        <FieldGroup>
          <VeeField v-slot="{ errors }" name="mode">
            <Field :data-invalid="!!errors.length || undefined" :data-disabled="readOnly || undefined">
              <FieldLabel for="settings-ai-mode">{{ t('settings.ai.mode') }}</FieldLabel>
              <Select
                :model-value="values.mode"
                :disabled="readOnly"
                @update:model-value="onModeChange"
              >
                <SelectTrigger id="settings-ai-mode" class="w-full" :aria-label="t('settings.ai.mode')">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem v-for="mode in PROVIDER_MODES" :key="mode" :value="mode">
                      {{ t(`settings.ai.modes.${MODE_LABEL_KEYS[mode]}`) }}
                    </SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
              <FieldError v-if="errors.length" :errors="errors" />
            </Field>
          </VeeField>

          <div v-if="!readOnly" class="flex flex-wrap items-center gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              data-testid="preset-subq-savant"
              @click="applySubqSavantPreset"
            >
              <Sparkles data-icon="inline-start" aria-hidden="true" />
              {{ t('settings.ai.presetSubqSavant') }}
            </Button>
            <span class="text-xs text-muted-foreground">
              {{ t('settings.ai.presetSubqSavantHint') }}
            </span>
          </div>

          <template v-if="isOpenAiCompatible">
            <VeeField
              v-slot="{ componentField, errors }"
              name="endpoint"
              :validate-on-blur="true"
              :validate-on-change="false"
              :validate-on-input="false"
            >
              <Field :data-invalid="!!errors.length || undefined" :data-disabled="readOnly || undefined">
                <FieldLabel for="settings-ai-endpoint">{{ t('settings.ai.endpoint') }}</FieldLabel>
                <Input
                  id="settings-ai-endpoint"
                  v-bind="componentField"
                  type="url"
                  :disabled="readOnly"
                  :placeholder="t('settings.ai.endpointPlaceholder')"
                  autocapitalize="none"
                  autocorrect="off"
                  spellcheck="false"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <FieldDescription>{{ t('settings.ai.endpointHint') }}</FieldDescription>
                <FieldError v-if="errors.length" :errors="errors" />
              </Field>
            </VeeField>

            <VeeField
              v-slot="{ componentField, errors }"
              name="modelId"
              :validate-on-blur="true"
              :validate-on-change="false"
              :validate-on-input="false"
            >
              <Field :data-invalid="!!errors.length || undefined" :data-disabled="readOnly || undefined">
                <FieldLabel for="settings-ai-model">{{ t('settings.ai.modelId') }}</FieldLabel>
                <Input
                  id="settings-ai-model"
                  v-bind="componentField"
                  class="font-mono"
                  :disabled="readOnly"
                  :placeholder="t('settings.ai.modelIdPlaceholder')"
                  autocapitalize="none"
                  autocorrect="off"
                  spellcheck="false"
                  :aria-invalid="errors.length ? 'true' : 'false'"
                />
                <FieldDescription>{{ t('settings.ai.modelIdHint') }}</FieldDescription>
                <FieldError v-if="errors.length" :errors="errors" />
              </Field>
            </VeeField>

            <VeeField v-slot="{ componentField, errors }" name="apiKey">
              <Field
                :data-invalid="!!errors.length || undefined"
                :data-disabled="readOnly || clearApiKeyChecked || undefined"
              >
                <div class="flex flex-wrap items-center justify-between gap-2">
                  <FieldLabel for="settings-ai-api-key">{{ t('settings.ai.apiKey') }}</FieldLabel>
                  <Badge :variant="settings.data.ai.apiKeyConfigured ? 'secondary' : 'outline'">
                    {{
                      settings.data.ai.apiKeyConfigured
                        ? t('settings.ai.keyConfigured')
                        : t('settings.ai.keyNotConfigured')
                    }}
                  </Badge>
                </div>
                <InputGroup>
                  <InputGroupInput
                    id="settings-ai-api-key"
                    v-bind="componentField"
                    :type="showApiKey ? 'text' : 'password'"
                    :disabled="readOnly || clearApiKeyChecked"
                    :placeholder="
                      settings.data.ai.apiKeyConfigured
                        ? t('settings.ai.apiKeyEditPlaceholder')
                        : t('settings.ai.apiKeyPlaceholder')
                    "
                    autocomplete="off"
                    autocapitalize="none"
                    autocorrect="off"
                    spellcheck="false"
                  />
                  <InputGroupAddon align="inline-end">
                    <InputGroupButton
                      type="button"
                      size="icon-xs"
                      :disabled="readOnly"
                      :aria-pressed="showApiKey"
                      :aria-label="showApiKey ? t('common.hidePassword') : t('common.showPassword')"
                      @click="showApiKey = !showApiKey"
                    >
                      <EyeOff v-if="showApiKey" aria-hidden="true" />
                      <Eye v-else aria-hidden="true" />
                    </InputGroupButton>
                  </InputGroupAddon>
                </InputGroup>
                <FieldDescription>{{ t('settings.ai.apiKeyHint') }}</FieldDescription>
                <FieldError v-if="errors.length" :errors="errors" />
              </Field>
            </VeeField>

            <Field
              v-if="settings.data.ai.apiKeyConfigured"
              orientation="horizontal"
              :data-disabled="readOnly || undefined"
            >
              <Checkbox
                id="settings-ai-clear-key"
                :disabled="readOnly"
                :model-value="clearApiKeyChecked"
                @update:model-value="onClearKeyChange"
              />
              <FieldLabel for="settings-ai-clear-key" class="font-normal">
                {{
                  clearApiKeyChecked
                    ? t('settings.ai.clearKeyPending')
                    : t('settings.ai.clearKey')
                }}
              </FieldLabel>
            </Field>
          </template>

          <template v-if="isEnabled">
            <VeeField v-slot="{ errors }" name="reasoningEffort">
              <Field :data-invalid="!!errors.length || undefined" :data-disabled="readOnly || undefined">
                <FieldLabel for="settings-ai-effort">{{ t('settings.ai.reasoningEffort') }}</FieldLabel>
                <Select
                  :model-value="values.reasoningEffort"
                  :disabled="readOnly"
                  @update:model-value="onEffortChange"
                >
                  <SelectTrigger
                    id="settings-ai-effort"
                    class="w-full"
                    :aria-label="t('settings.ai.reasoningEffort')"
                  >
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectGroup>
                      <SelectItem v-for="effort in EFFORTS" :key="effort" :value="effort">
                        {{ t(`settings.ai.${EFFORT_LABEL_KEYS[effort]}`) }}
                      </SelectItem>
                    </SelectGroup>
                  </SelectContent>
                </Select>
                <FieldError v-if="errors.length" :errors="errors" />
              </Field>
            </VeeField>

            <Field orientation="horizontal" :data-disabled="readOnly || undefined">
              <Switch
                id="settings-ai-confirm"
                :disabled="readOnly"
                :model-value="Boolean(values.requireConfirmation)"
                @update:model-value="onConfirmationChange"
              />
              <div class="flex flex-col gap-0.5">
                <FieldLabel for="settings-ai-confirm" class="font-normal">
                  {{ t('settings.ai.requireConfirmation') }}
                </FieldLabel>
                <FieldDescription>{{ t('settings.ai.requireConfirmationHint') }}</FieldDescription>
              </div>
            </Field>
          </template>
        </FieldGroup>

        <Alert
          v-if="testResult"
          :variant="testResult.ok ? 'default' : 'destructive'"
        >
          <CheckCircle2 v-if="testResult.ok" aria-hidden="true" />
          <XCircle v-else aria-hidden="true" />
          <AlertDescription>
            {{
              testResult.ok
                ? t('settings.ai.testOk', { latency: testResult.latencyMs ?? 0 })
                : t('settings.ai.testFailed', { error: testResult.error ?? t('settings.saveFailed') })
            }}
          </AlertDescription>
        </Alert>
      </CardContent>

      <CardFooter class="flex-wrap justify-between gap-2 pt-6">
        <Button
          v-if="isOpenAiCompatible"
          type="button"
          variant="outline"
          :disabled="readOnly || testing || isSubmitting"
          @click="runConnectionTest"
        >
          <Spinner v-if="testing" data-icon="inline-start" />
          <PlugZap v-else data-icon="inline-start" aria-hidden="true" />
          {{ testing ? t('settings.ai.testing') : t('settings.ai.testConnection') }}
        </Button>
        <div class="ml-auto">
          <Button type="submit" :disabled="readOnly || isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ t('settings.ai.save') }}
          </Button>
        </div>
      </CardFooter>
    </form>
  </Card>
</template>

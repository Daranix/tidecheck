<script setup lang="ts">
import { AlertCircle, CheckCircle2, Eye, EyeOff, Radar } from '@lucide/vue'
import type { AcceptableValue } from 'reka-ui'
import { Field as VeeField, useForm } from 'vee-validate'
import { computed, shallowRef, useTemplateRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import type { CodeRepositoryInput, CodeRepositoryView } from '@/api/types'
import { Badge } from '@/components/ui/badge'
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
import { repositoryNameFromGitUrl } from '@/lib/gitUrl'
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

type ConnectionStatus = 'idle' | 'checking' | 'reachable' | 'unreachable'

const connectionStatus = shallowRef<ConnectionStatus>('idle')
const connectionMessage = shallowRef('')
const remoteBranches = shallowRef<string[]>([])
const defaultBranch = shallowRef<string | null>(null)
const suggestedName = shallowRef('')

const validationSchema = computed(() => toZodTypedSchema(createCodeRepositorySchema(t)))

const { handleSubmit, isSubmitting, resetForm, setFieldValue, validateField, values } = useForm({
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

/** Only the branches the remote advertised, plus a typed value that is not in that list. */
const branchOptions = computed(() => {
  const current = String(values.branch ?? '').trim()
  const options = [...remoteBranches.value]
  if (current && !options.includes(current)) {
    options.unshift(current)
  }
  return options
})

const useBranchSelect = computed(() => remoteBranches.value.length > 0)

function resetConnectionStatus(): void {
  connectionStatus.value = 'idle'
  connectionMessage.value = ''
  remoteBranches.value = []
  defaultBranch.value = null
}

watch(
  () => [open.value, repository] as const,
  ([isOpen, target]) => {
    if (!isOpen) return
    showCredential.value = false
    suggestedName.value = ''
    resetConnectionStatus()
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

// A new URL invalidates the previous probe: its branches belong to another remote.
watch(
  () => values.gitUrl,
  (url, previous) => {
    if (url === previous) return
    resetConnectionStatus()
    if (isEditing.value) return
    const derived = repositoryNameFromGitUrl(String(url ?? ''))
    const currentName = String(values.name ?? '').trim()
    if (derived && (currentName === '' || currentName === suggestedName.value)) {
      setFieldValue('name', derived)
    }
    suggestedName.value = derived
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

function onBranchChange(value: AcceptableValue): void {
  setFieldValue('branch', typeof value === 'string' ? value : '')
}

async function checkConnection(): Promise<void> {
  const gitUrl = String(values.gitUrl ?? '').trim()
  if (!gitUrl) return
  const { valid } = await validateField('gitUrl')
  if (!valid) return

  connectionStatus.value = 'checking'
  connectionMessage.value = ''
  try {
    const result = await codeRepositories.checkConnectivity({
      gitUrl,
      credential: values.clearCredential ? '' : String(values.credential ?? ''),
      codeRepositoryId: repository?.id,
    })
    remoteBranches.value = result.branches
    defaultBranch.value = result.defaultBranch
    if (!result.reachable) {
      connectionStatus.value = 'unreachable'
      connectionMessage.value = result.message || t('codeRepositories.connectionUnreachable')
      return
    }
    connectionStatus.value = 'reachable'
    const currentBranch = String(values.branch ?? '').trim()
    const fallback = result.defaultBranch ?? result.branches[0] ?? ''
    if (fallback && !result.branches.includes(currentBranch)) {
      setFieldValue('branch', fallback)
    }
  } catch (cause) {
    connectionStatus.value = 'unreachable'
    connectionMessage.value =
      cause instanceof Error ? cause.message : t('codeRepositories.connectionUnreachable')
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
    <SheetContent class="sm:max-w-md" data-testid="code-repository-form">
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
        class="flex min-h-0 flex-1 flex-col gap-5 px-4 pb-4"
        @submit="submit"
      >
        <FieldGroup class="min-h-0 flex-1 overflow-y-auto pr-1">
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
              <FieldDescription v-if="!isEditing">
                {{ t('codeRepositories.nameHint') }}
              </FieldDescription>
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

              <div class="flex flex-wrap items-center gap-2 pt-1">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  data-testid="check-connectivity"
                  :disabled="connectionStatus === 'checking'"
                  @click="checkConnection"
                >
                  <Spinner v-if="connectionStatus === 'checking'" data-icon="inline-start" />
                  <Radar v-else data-icon="inline-start" aria-hidden="true" />
                  {{
                    connectionStatus === 'checking'
                      ? t('codeRepositories.checkingConnection')
                      : t('codeRepositories.checkConnection')
                  }}
                </Button>
                <Badge
                  v-if="connectionStatus === 'reachable'"
                  variant="outline"
                  data-testid="connectivity-status"
                  class="border-status-success/30 bg-status-success-bg text-status-success"
                >
                  <CheckCircle2 aria-hidden="true" />
                  {{ t('codeRepositories.connectionReachable') }}
                </Badge>
                <Badge
                  v-else-if="connectionStatus === 'unreachable'"
                  variant="outline"
                  data-testid="connectivity-status"
                  class="border-severity-critical/30 bg-severity-critical-bg text-severity-critical"
                >
                  <AlertCircle aria-hidden="true" />
                  {{ t('codeRepositories.connectionUnreachable') }}
                </Badge>
              </div>

              <p
                v-if="connectionStatus === 'reachable'"
                class="text-xs text-muted-foreground"
                data-testid="connectivity-branches"
                role="status"
              >
                <template v-if="defaultBranch">
                  {{ t('codeRepositories.connectionDefaultBranch', { branch: defaultBranch }) }}
                  ·
                </template>
                {{ t('codeRepositories.connectionBranchesLoaded', { count: remoteBranches.length }) }}
              </p>
              <p
                v-if="connectionStatus === 'unreachable' && connectionMessage"
                class="text-xs text-destructive"
                role="alert"
              >
                {{ connectionMessage }}
              </p>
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
              <Select
                v-if="useBranchSelect"
                :model-value="String(values.branch ?? '')"
                @update:model-value="onBranchChange"
              >
                <SelectTrigger
                  id="code-repo-branch"
                  class="w-full"
                  :aria-label="t('codeRepositories.branch')"
                >
                  <SelectValue :placeholder="t('codeRepositories.branchPlaceholder')" />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem v-for="branch in branchOptions" :key="branch" :value="branch">
                      {{ branch }}
                      <span v-if="branch === defaultBranch" class="text-muted-foreground">
                        ({{ t('codeRepositories.branchDefaultSuffix') }})
                      </span>
                    </SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
              <Input
                v-else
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
          <Button type="submit" data-testid="submit-code-repository" :disabled="isSubmitting">
            <Spinner v-if="isSubmitting" data-icon="inline-start" />
            {{ isEditing ? t('common.save') : t('codeRepositories.add') }}
          </Button>
        </SheetFooter>
      </form>
    </SheetContent>
  </Sheet>
</template>

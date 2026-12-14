<script setup lang="ts">
import { AlertCircle, Copy, Sparkles, Square } from '@lucide/vue'
import type { AcceptableValue } from 'reka-ui'
import { computed, onBeforeUnmount, onMounted, shallowRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import type {
  RepoAuditContextMeta,
  RepoAuditFocus,
  RepoAuditPhase,
  RepoAuditRequestInput,
  RepoAuditUsage,
} from '@/api/types'
import { AiMarkdown } from '@/components/ai-elements'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import {
  Field,
  FieldDescription,
  FieldGroup,
  FieldLabel,
} from '@/components/ui/field'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Skeleton } from '@/components/ui/skeleton'
import { Spinner } from '@/components/ui/spinner'
import { Textarea } from '@/components/ui/textarea'
import { useTidecheckI18n } from '@/i18n'
import { formatCount } from '@/lib/analysisInsights'
import { appUrl } from '@/lib/basePath'
import { apiErrorPayloadSchema, parseRepoAuditEvent } from '@/schemas/repoAudit'
import { useImagesStore } from '@/stores/images'

const NO_LINKED_IMAGE = '__none__'
const FOCUS_OPTIONS: readonly RepoAuditFocus[] = [
  'SECURITY_AUDIT',
  'AUTH_FLOWS',
  'REMEDIATION_PATCHES',
]
const FOCUS_LABEL_KEYS: Record<RepoAuditFocus, 'focusSecurity' | 'focusAuth' | 'focusPatches'> = {
  SECURITY_AUDIT: 'focusSecurity',
  AUTH_FLOWS: 'focusAuth',
  REMEDIATION_PATCHES: 'focusPatches',
}

const { codeRepositoryId } = defineProps<{
  codeRepositoryId: string
}>()

const images = useImagesStore()
const { t } = useTidecheckI18n()

const focus = shallowRef<RepoAuditFocus>('SECURITY_AUDIT')
const linkedImageId = shallowRef<string>(NO_LINKED_IMAGE)
const customInstructions = shallowRef('')
const status = shallowRef<'idle' | 'streaming' | 'done' | 'error'>('idle')
const phase = shallowRef<RepoAuditPhase | null>(null)
const contextMeta = shallowRef<RepoAuditContextMeta | null>(null)
const auditText = shallowRef('')
const usage = shallowRef<RepoAuditUsage | null>(null)
const errorMessage = shallowRef<string | null>(null)

let activeController: AbortController | null = null

const activeImages = computed(() => images.items.filter((item) => item.status === 'ACTIVE'))
const isStreaming = computed(() => status.value === 'streaming')
const hasOutput = computed(() => auditText.value.length > 0)
const displayedTokens = computed(() => {
  if (!contextMeta.value) return ''
  if (typeof usage.value?.prompt_tokens === 'number') {
    return t('codeRepositories.aiAudit.tokensPrompt', {
      tokens: formatCount(usage.value.prompt_tokens),
    })
  }
  return t('codeRepositories.aiAudit.tokensEstimated', {
    tokens: formatCount(contextMeta.value.estimatedTokens),
  })
})

function onFocusChange(value: AcceptableValue): void {
  if (value === 'SECURITY_AUDIT' || value === 'AUTH_FLOWS' || value === 'REMEDIATION_PATCHES') {
    focus.value = value
  }
}

function onLinkedImageChange(value: AcceptableValue): void {
  if (typeof value === 'string') {
    linkedImageId.value = value
  }
}

function abortActiveStream(): void {
  if (activeController) {
    activeController.abort()
    activeController = null
  }
}

function stopAudit(): void {
  abortActiveStream()
  if (status.value === 'streaming') {
    status.value = auditText.value ? 'done' : 'idle'
    phase.value = null
  }
}

function resetAuditState(): void {
  abortActiveStream()
  status.value = 'idle'
  phase.value = null
  contextMeta.value = null
  auditText.value = ''
  usage.value = null
  errorMessage.value = null
}

function applySseFrame(rawFrame: string): void {
  const trimmed = rawFrame.trim()
  if (!trimmed) return

  let eventName = 'message'
  const dataLines: string[] = []
  for (const line of trimmed.split(/\r?\n/)) {
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart())
    }
  }
  if (dataLines.length === 0) return

  const event = parseRepoAuditEvent(eventName, dataLines.join('\n'))
  if (!event) return

  switch (event.type) {
    case 'status':
      phase.value = event.phase
      break
    case 'context':
      contextMeta.value = event.meta
      break
    case 'delta':
      auditText.value += event.text
      break
    case 'done':
      if (event.usage) {
        usage.value = event.usage
      }
      phase.value = null
      if (status.value === 'streaming') {
        status.value = 'done'
      }
      break
    case 'error':
      errorMessage.value = event.error || t('codeRepositories.aiAudit.failed')
      phase.value = null
      status.value = 'error'
      break
  }
}

async function runAudit(): Promise<void> {
  if (isStreaming.value) return
  abortActiveStream()

  const controller = new AbortController()
  activeController = controller
  status.value = 'streaming'
  phase.value = 'checkout'
  contextMeta.value = null
  auditText.value = ''
  usage.value = null
  errorMessage.value = null

  const trimmedInstructions = customInstructions.value.trim()
  const payload: RepoAuditRequestInput = {
    focus: focus.value,
    imageId: linkedImageId.value === NO_LINKED_IMAGE ? null : linkedImageId.value,
    customInstructions: trimmedInstructions ? trimmedInstructions : null,
  }

  try {
    const response = await fetch(
      appUrl(`/api/code-repositories/${encodeURIComponent(codeRepositoryId)}/ai-audit`),
      {
        method: 'POST',
        credentials: 'include',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'text/event-stream',
        },
        body: JSON.stringify(payload),
        signal: controller.signal,
      },
    )

    if (!response.ok) {
      let message = `Request failed: ${response.status}`
      try {
        const body = apiErrorPayloadSchema.safeParse(await response.json())
        if (body.success && body.data.error) message = body.data.error
      } catch {
        // Non-JSON error response.
      }
      errorMessage.value = message
      phase.value = null
      status.value = 'error'
      return
    }

    if (!response.body) {
      const text = await response.text()
      for (const frame of text.split(/\r?\n\r?\n/)) {
        applySseFrame(frame)
      }
      if (status.value === 'streaming') {
        status.value = 'done'
        phase.value = null
      }
      return
    }

    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''

    const onAbort = () => {
      void reader.cancel().catch(() => undefined)
    }
    controller.signal.addEventListener('abort', onAbort, { once: true })

    try {
      while (true) {
        if (controller.signal.aborted) break
        const { done, value } = await reader.read()
        if (done) break
        if (value) {
          buffer += decoder.decode(value, { stream: true })
          const parts = buffer.split(/\r?\n\r?\n/)
          buffer = parts.pop() ?? ''
          for (const frame of parts) {
            applySseFrame(frame)
          }
        }
      }
    } finally {
      controller.signal.removeEventListener('abort', onAbort)
    }

    if (controller.signal.aborted) {
      phase.value = null
      status.value = auditText.value ? 'done' : 'idle'
      return
    }

    buffer += decoder.decode()
    if (buffer.trim()) {
      for (const frame of buffer.split(/\r?\n\r?\n/)) {
        applySseFrame(frame)
      }
    }

    if (status.value === 'streaming') {
      phase.value = null
      status.value = 'done'
    }
  } catch (cause) {
    if (controller.signal.aborted || (cause instanceof DOMException && cause.name === 'AbortError')) {
      phase.value = null
      status.value = auditText.value ? 'done' : 'idle'
      return
    }
    errorMessage.value =
      cause instanceof Error ? cause.message : t('codeRepositories.aiAudit.failed')
    phase.value = null
    status.value = 'error'
  } finally {
    if (activeController === controller) {
      activeController = null
    }
  }
}

async function copyReport(): Promise<void> {
  if (!auditText.value || !navigator.clipboard?.writeText) return
  try {
    await navigator.clipboard.writeText(auditText.value)
    toast.success(t('codeRepositories.aiAudit.copied'))
  } catch {
    // Ignore clipboard failure in restricted contexts.
  }
}

onMounted(() => {
  if (!images.ready) {
    void images.load()
  }
})

watch(
  () => codeRepositoryId,
  () => {
    resetAuditState()
  },
)

onBeforeUnmount(() => {
  abortActiveStream()
})
</script>

<template>
  <div class="flex flex-col gap-5" data-testid="repo-ai-audit-panel">
    <div class="flex flex-col gap-1">
      <h3 class="text-sm font-semibold text-foreground">
        {{ t('codeRepositories.aiAudit.title') }}
      </h3>
      <p class="text-xs text-muted-foreground">
        {{ t('codeRepositories.aiAudit.description') }}
      </p>
    </div>

    <FieldGroup class="grid gap-4 md:grid-cols-2">
      <Field :data-disabled="isStreaming || undefined">
        <FieldLabel for="repo-audit-focus">{{ t('codeRepositories.aiAudit.focusLabel') }}</FieldLabel>
        <Select
          :model-value="focus"
          :disabled="isStreaming"
          @update:model-value="onFocusChange"
        >
          <SelectTrigger
            id="repo-audit-focus"
            data-testid="repo-audit-focus"
            class="w-full"
            :aria-label="t('codeRepositories.aiAudit.focusLabel')"
          >
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            <SelectGroup>
              <SelectItem v-for="item in FOCUS_OPTIONS" :key="item" :value="item">
                {{ t(`codeRepositories.aiAudit.${FOCUS_LABEL_KEYS[item]}`) }}
              </SelectItem>
            </SelectGroup>
          </SelectContent>
        </Select>
      </Field>

      <Field :data-disabled="isStreaming || undefined">
        <FieldLabel for="repo-audit-image">
          {{ t('codeRepositories.aiAudit.linkedImageLabel') }}
        </FieldLabel>
        <Select
          :model-value="linkedImageId"
          :disabled="isStreaming"
          @update:model-value="onLinkedImageChange"
        >
          <SelectTrigger
            id="repo-audit-image"
            data-testid="repo-audit-image"
            class="w-full"
            :aria-label="t('codeRepositories.aiAudit.linkedImageLabel')"
          >
            <SelectValue :placeholder="t('codeRepositories.aiAudit.linkedImagePlaceholder')" />
          </SelectTrigger>
          <SelectContent>
            <SelectGroup>
              <SelectItem :value="NO_LINKED_IMAGE">
                {{ t('codeRepositories.aiAudit.linkedImageNone') }}
              </SelectItem>
              <SelectItem v-for="img in activeImages" :key="img.id" :value="img.id">
                {{ img.reference }}
              </SelectItem>
            </SelectGroup>
          </SelectContent>
        </Select>
        <FieldDescription>{{ t('codeRepositories.aiAudit.linkedImageHint') }}</FieldDescription>
      </Field>

      <Field class="md:col-span-2" :data-disabled="isStreaming || undefined">
        <FieldLabel for="repo-audit-instructions">
          {{ t('codeRepositories.aiAudit.instructionsLabel') }}
        </FieldLabel>
        <Textarea
          id="repo-audit-instructions"
          v-model="customInstructions"
          data-testid="repo-audit-instructions"
          :disabled="isStreaming"
          :maxlength="2000"
          :rows="2"
          :placeholder="t('codeRepositories.aiAudit.instructionsPlaceholder')"
        />
      </Field>
    </FieldGroup>

    <div class="flex flex-wrap items-center gap-2">
      <Button
        type="button"
        data-testid="run-repo-ai-audit"
        :disabled="isStreaming"
        @click="runAudit"
      >
        <Spinner v-if="isStreaming" data-icon="inline-start" />
        <Sparkles v-else data-icon="inline-start" aria-hidden="true" />
        {{ isStreaming ? t('codeRepositories.aiAudit.running') : t('codeRepositories.aiAudit.run') }}
      </Button>

      <Button
        v-if="isStreaming"
        type="button"
        variant="outline"
        data-testid="stop-repo-ai-audit"
        @click="stopAudit"
      >
        <Square data-icon="inline-start" aria-hidden="true" />
        {{ t('codeRepositories.aiAudit.stop') }}
      </Button>

      <Button
        v-if="hasOutput"
        type="button"
        variant="outline"
        data-testid="copy-repo-ai-audit"
        @click="copyReport"
      >
        <Copy data-icon="inline-start" aria-hidden="true" />
        {{ t('codeRepositories.aiAudit.copy') }}
      </Button>
    </div>

    <div
      v-if="contextMeta"
      data-testid="repo-audit-context"
      class="flex flex-col gap-2 rounded-md border border-border bg-muted/30 p-3"
    >
      <div class="flex flex-wrap items-center gap-2">
        <span class="text-xs font-medium text-foreground">
          {{ t('codeRepositories.aiAudit.contextSummaryTitle') }}
        </span>
        <Badge variant="secondary">{{ t('codeRepositories.aiAudit.zeroRagBadge') }}</Badge>
        <Badge variant="outline" class="font-mono">{{ contextMeta.modelId }}</Badge>
        <Badge variant="outline" class="font-mono tabular-nums">
          {{
            t('codeRepositories.aiAudit.filesStat', {
              included: formatCount(contextMeta.includedFiles),
              total: formatCount(contextMeta.totalFiles),
            })
          }}
        </Badge>
        <Badge variant="outline" class="tabular-nums">
          {{
            t('codeRepositories.aiAudit.linesStat', {
              lines: formatCount(contextMeta.totalLines),
            })
          }}
        </Badge>
        <Badge variant="outline" class="font-mono tabular-nums">
          {{ displayedTokens }}
        </Badge>
        <Badge variant="outline" class="tabular-nums">
          {{
            t('codeRepositories.aiAudit.semgrepStat', {
              count: formatCount(contextMeta.semgrepFindingCount),
            })
          }}
        </Badge>
        <Badge v-if="contextMeta.linkedImageReference" variant="outline" class="font-mono">
          {{
            t('codeRepositories.aiAudit.linkedImageStat', {
              reference: contextMeta.linkedImageReference,
              findings: formatCount(contextMeta.linkedImageFindingCount),
              packages: formatCount(contextMeta.linkedImagePackageCount),
            })
          }}
        </Badge>
      </div>

      <Alert v-if="contextMeta.truncated">
        <AlertCircle aria-hidden="true" />
        <AlertDescription>
          {{
            t('codeRepositories.aiAudit.truncatedWarning', {
              included: formatCount(contextMeta.includedFiles),
              total: formatCount(contextMeta.totalFiles),
            })
          }}
        </AlertDescription>
      </Alert>
    </div>

    <Alert v-if="errorMessage" variant="destructive" data-testid="repo-audit-error">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ errorMessage }}</AlertDescription>
    </Alert>

    <div aria-live="polite" class="flex flex-col gap-3">
      <div v-if="isStreaming && !hasOutput" class="flex flex-col gap-2 py-2">
        <span class="flex items-center gap-2 text-xs text-muted-foreground">
          <Spinner class="size-3.5" />
          {{
            phase === 'checkout'
              ? t('codeRepositories.aiAudit.phaseCheckout')
              : t('codeRepositories.aiAudit.phaseStreaming')
          }}
        </span>
        <Skeleton class="h-4 w-full" />
        <Skeleton class="h-4 w-5/6" />
        <Skeleton class="h-4 w-2/3" />
      </div>

      <div
        v-if="hasOutput"
        data-testid="repo-audit-output"
        class="flex flex-col gap-2 rounded-md border border-border bg-card p-4"
      >
        <p class="text-xs text-muted-foreground">
          {{ t('codeRepositories.aiAudit.advisoryHint') }}
        </p>
        <AiMarkdown :content="auditText" />
      </div>

      <p
        v-else-if="!isStreaming && !errorMessage"
        class="text-sm text-muted-foreground"
      >
        {{ t('codeRepositories.aiAudit.empty') }}
      </p>
    </div>
  </div>
</template>

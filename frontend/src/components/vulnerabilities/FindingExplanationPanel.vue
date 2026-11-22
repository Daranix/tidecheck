<script setup lang="ts">
import { AlertCircle, RefreshCw, Sparkles, Square } from '@lucide/vue'
import { computed } from 'vue'
import type { FindingView } from '@/api/types'
import { AiMarkdown } from '@/components/ai-elements'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useTidecheckI18n } from '@/i18n'
import { useFindingsStore } from '@/stores/findings'

const { finding, canExplain } = defineProps<{
  finding: FindingView
  canExplain: boolean
}>()

const findings = useFindingsStore()
const { t } = useTidecheckI18n()

const explanation = computed(() => findings.explanations[finding.id] ?? null)
const isStreaming = computed(() => explanation.value?.status === 'streaming')
const hasText = computed(() => Boolean(explanation.value?.text))

function startExplanation(force = false): void {
  void findings.explain(finding.id, { force })
}

function stop(): void {
  findings.stopExplanation(finding.id)
}
</script>

<template>
  <section
    v-if="canExplain"
    aria-label="AI finding explanation"
    class="flex flex-col gap-3 rounded-lg border border-border bg-muted/20 p-3.5"
  >
    <div class="flex flex-wrap items-center justify-between gap-2">
      <Badge variant="secondary">
        <Sparkles aria-hidden="true" />
        {{ t('findings.explainAiGenerated') }}
      </Badge>

      <div class="flex items-center gap-2">
        <Button
          v-if="isStreaming"
          type="button"
          variant="outline"
          size="sm"
          @click="stop"
        >
          <Square data-icon="inline-start" aria-hidden="true" />
          {{ t('findings.explainStop') }}
        </Button>
        <Button
          v-else-if="hasText"
          type="button"
          variant="outline"
          size="sm"
          @click="startExplanation(true)"
        >
          <RefreshCw data-icon="inline-start" aria-hidden="true" />
          {{ t('findings.explainRegenerate') }}
        </Button>
        <Button
          v-else
          type="button"
          variant="outline"
          size="sm"
          @click="startExplanation(false)"
        >
          <Sparkles data-icon="inline-start" aria-hidden="true" />
          {{ t('findings.explain') }}
        </Button>
      </div>
    </div>

    <p class="text-xs text-muted-foreground">
      {{ t('findings.explainAdvisoryHint') }}
    </p>

    <Alert v-if="explanation?.error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ explanation.error || t('findings.explainFailed') }}</AlertDescription>
    </Alert>

    <div aria-live="polite" class="flex flex-col gap-2">
      <div v-if="isStreaming && !hasText" class="flex flex-col gap-2 py-1">
        <span class="text-xs text-muted-foreground">{{ t('findings.explaining') }}</span>
        <Skeleton class="h-3.5 w-full" />
        <Skeleton class="h-3.5 w-5/6" />
        <Skeleton class="h-3.5 w-2/3" />
      </div>

      <AiMarkdown
        v-if="hasText"
        :content="explanation?.text ?? ''"
        class="max-h-96 overflow-y-auto rounded-md border border-border bg-card p-3 text-foreground"
      />
    </div>
  </section>
</template>

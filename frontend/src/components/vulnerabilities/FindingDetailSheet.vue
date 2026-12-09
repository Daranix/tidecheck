<script setup lang="ts">
import type { CodeFindingView, FindingView } from '@/api/types'
import { apiFetch } from '@/api/client'
import { computed, ref, watch } from 'vue'
import { toast } from 'vue-sonner'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Collapsible,
  CollapsibleContent,
  CollapsibleTrigger,
} from '@/components/ui/collapsible'
import { ScrollArea } from '@/components/ui/scroll-area'
import { Separator } from '@/components/ui/separator'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import { Spinner } from '@/components/ui/spinner'
import { Textarea } from '@/components/ui/textarea'
import FindingExplanationPanel from '@/components/vulnerabilities/FindingExplanationPanel.vue'
import { useTidecheckI18n } from '@/i18n'
import { useSettingsStore } from '@/stores/settings'
import { useFindingsStore } from '@/stores/findings'

const open = defineModel<boolean>('open', { default: false })

const emit = defineEmits<{
  codeTriageChange: []
}>()

const { finding } = defineProps<{
  finding: FindingView | CodeFindingView | null
}>()

const settings = useSettingsStore()
const findings = useFindingsStore()
const { t } = useTidecheckI18n()

const ignoredDraft = ref(false)
const noteDraft = ref('')
const saving = ref(false)

watch(
  () => finding,
  (current) => {
    ignoredDraft.value = current?.ignored ?? false
    noteDraft.value = current?.note ?? ''
  },
  { immediate: true },
)

const triageDirty = computed(() => {
  if (!finding) return false
  return (
    ignoredDraft.value !== finding.ignored
    || noteDraft.value.trim() !== (finding.note ?? '')
  )
})

async function saveTriage(): Promise<void> {
  if (!finding || saving.value) return
  saving.value = true
  try {
    const payload = { ignored: ignoredDraft.value, note: noteDraft.value.trim() }
    if (finding.source === 'CODE') {
      await apiFetch<void>(`/code-findings/${finding.id}/triage`, {
        method: 'PATCH',
        body: JSON.stringify(payload),
      })
      emit('codeTriageChange')
    } else {
      await findings.updateTriage(finding.id, payload)
    }
    toast.success(t('findings.triageSaved'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('findings.triageFailed'))
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-lg">
      <SheetHeader>
        <SheetTitle class="flex items-center gap-2 font-mono">
          {{ finding?.source === 'CODE' ? finding.ruleId : finding?.vulnId ?? t('findings.triageTitle') }}
        </SheetTitle>
        <SheetDescription>{{ t('findings.triageDescription') }}</SheetDescription>
      </SheetHeader>

      <ScrollArea v-if="finding" class="min-h-0 flex-1 px-4 pb-6">
        <div class="flex flex-col gap-5">
          <div class="flex flex-wrap items-center gap-2">
            <SeverityBadge :severity="finding.severity" />
            <template v-if="finding.source === 'CODE'">
              <Badge variant="secondary">{{ t('findings.codeSource') }}</Badge>
              <Badge variant="outline" class="font-mono">
                {{ t('codeRepositories.codeAnalysisHistoryTitle') }} #{{ finding.analysisJobId }}
              </Badge>
            </template>
            <template v-else>
              <Badge variant="secondary" class="font-mono">{{ finding.scanner }}</Badge>
              <Badge variant="outline" class="font-mono">
                {{ t('findings.scanJob') }} #{{ finding.scanJobId }}
              </Badge>
            </template>
            <Badge v-if="finding.ignored" variant="outline">
              {{ t('findings.ignored') }}
            </Badge>
          </div>

          <div class="flex flex-col gap-3">
            <div class="flex items-center justify-between gap-2">
              <label class="text-xs font-medium text-muted-foreground" for="finding-ignored">
                {{ t('findings.ignored') }}
              </label>
              <Checkbox
                id="finding-ignored"
                :model-value="ignoredDraft"
                @update:model-value="(checked) => (ignoredDraft = checked === true)"
              />
            </div>
            <div class="flex flex-col gap-2">
              <label class="text-xs font-medium text-muted-foreground" for="finding-note">
                {{ t('findings.note') }}
              </label>
              <Textarea
                id="finding-note"
                v-model="noteDraft"
                :maxlength="500"
                :rows="3"
                :placeholder="t('findings.notePlaceholder')"
              />
            </div>
            <div class="flex justify-end">
              <Button type="button" size="sm" :disabled="!triageDirty || saving" @click="saveTriage">
                <Spinner v-if="saving" data-icon="inline-start" />
                {{ t('findings.saveTriage') }}
              </Button>
            </div>
          </div>

          <dl
            v-if="finding.source === 'CODE'"
            class="grid grid-cols-2 gap-4 rounded-lg border border-border bg-muted/40 p-4 text-sm"
          >
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">{{ t('findings.repository') }}</dt>
              <dd class="text-xs text-foreground">{{ finding.codeRepositoryName }}</dd>
            </div>
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">{{ t('findings.ruleId') }}</dt>
              <dd class="font-mono text-xs text-foreground">{{ finding.ruleId }}</dd>
            </div>
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">{{ t('findings.fileLocation') }}</dt>
              <dd class="font-mono text-xs text-foreground">
                {{ finding.filePath }}:{{ finding.startLine }}<template v-if="finding.endLine !== finding.startLine">–{{ finding.endLine }}</template>
              </dd>
            </div>
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">{{ t('findings.created') }}</dt>
              <dd class="text-xs">
                <TimestampCell :value="finding.createdAt" mode="datetime" />
              </dd>
            </div>
          </dl>

          <dl v-else class="grid grid-cols-2 gap-4 rounded-lg border border-border bg-muted/40 p-4 text-sm">
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">{{ t('findings.component') }}</dt>
              <dd class="font-mono text-xs text-foreground">
                {{ finding.component }}{{ finding.version ? `@${finding.version}` : '' }}
              </dd>
            </div>
            <div class="flex flex-col gap-1">
              <dt class="text-xs font-medium text-muted-foreground">{{ t('findings.created') }}</dt>
              <dd class="text-xs">
                <TimestampCell :value="finding.createdAt" mode="datetime" />
              </dd>
            </div>
          </dl>

          <FindingExplanationPanel
            v-if="finding.source !== 'CODE' && settings.findingExplanationAvailable"
            :finding="finding"
            :can-explain="settings.findingExplanationAvailable"
          />

          <Separator />

          <div class="flex flex-col gap-2">
            <div class="flex items-center justify-between gap-2">
              <h3 class="text-sm font-semibold text-foreground">{{ t('findings.detail') }}</h3>
              <span class="text-xs text-muted-foreground">
                {{ finding.source === 'CODE' ? t('findings.codeSource') : t('findings.scannerOutputLabel') }}
              </span>
            </div>
            <p class="rounded-lg border border-border bg-muted/30 p-3 text-sm leading-relaxed whitespace-pre-wrap text-foreground">
              {{ finding.source === 'CODE' ? finding.message : finding.detail || t('findings.noDetail') }}
            </p>
            <Collapsible v-if="finding.source !== 'CODE' && finding.sources.length > 1">
              <CollapsibleTrigger as-child>
                <Button type="button" variant="ghost" size="sm" class="w-fit px-0">
                  {{ t('findings.allScannerDescriptions', { count: finding.sources.length }) }}
                </Button>
              </CollapsibleTrigger>
              <CollapsibleContent>
                <div class="flex flex-col gap-3 pt-1">
                  <div
                    v-for="source in finding.sources"
                    :key="source.scanner"
                    class="rounded-lg border border-border p-3"
                  >
                    <Badge variant="secondary" class="font-mono">{{ source.scanner }}</Badge>
                    <p class="mt-2 text-sm leading-relaxed whitespace-pre-wrap text-foreground">
                      {{ source.description || t('findings.noDescription') }}
                    </p>
                  </div>
                </div>
              </CollapsibleContent>
            </Collapsible>
            <pre
              v-if="finding.source === 'CODE' && finding.codeSnippet"
              class="overflow-x-auto rounded-lg border border-border bg-muted/30 p-3 font-mono text-xs text-foreground"
            >{{ finding.codeSnippet }}</pre>
          </div>
        </div>
      </ScrollArea>
    </SheetContent>
  </Sheet>
</template>

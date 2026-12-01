<script setup lang="ts">
import type { CodeFindingView, FindingView } from '@/api/types'
import type { AcceptableValue } from 'reka-ui'
import { apiFetch } from '@/api/client'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Badge } from '@/components/ui/badge'
import { ScrollArea } from '@/components/ui/scroll-area'
import { Separator } from '@/components/ui/separator'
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
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import FindingExplanationPanel from '@/components/vulnerabilities/FindingExplanationPanel.vue'
import { useTidecheckI18n } from '@/i18n'
import { useDomainLabels } from '@/i18n/domain'
import { useSettingsStore } from '@/stores/settings'
import { useFindingsStore } from '@/stores/findings'

const open = defineModel<boolean>('open', { default: false })

const emit = defineEmits<{
  codeStatusChange: []
}>()

const { finding } = defineProps<{
  finding: FindingView | CodeFindingView | null
}>()

const settings = useSettingsStore()
const findings = useFindingsStore()
const { t } = useTidecheckI18n()
const { findingStatusLabels } = useDomainLabels()

const STATUS_VALUES = ['OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED'] as const

async function onStatusChange(value: AcceptableValue): Promise<void> {
  if (!finding || typeof value !== 'string') return
  if (!STATUS_VALUES.includes(value as (typeof STATUS_VALUES)[number])) return
  const status = value as typeof finding.status
  if (finding.source === 'CODE') {
    await apiFetch<void>(`/code-findings/${finding.id}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status }),
    })
    emit('codeStatusChange')
    return
  }
  await findings.setStatus(finding.id, status)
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
          </div>

          <div class="flex flex-col gap-2">
            <label class="text-xs font-medium text-muted-foreground" for="finding-status">
              {{ t('findings.status') }}
            </label>
            <Select :model-value="finding.status" @update:model-value="onStatusChange">
              <SelectTrigger
                id="finding-status"
                class="w-full"
                :aria-label="`${finding.source === 'CODE' ? finding.ruleId : finding.vulnId} ${t('findings.status')}`"
              >
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                <SelectGroup>
                  <SelectItem v-for="status in STATUS_VALUES" :key="status" :value="status">
                    {{ findingStatusLabels[status] }}
                  </SelectItem>
                </SelectGroup>
              </SelectContent>
            </Select>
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

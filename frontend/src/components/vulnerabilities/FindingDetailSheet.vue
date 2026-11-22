<script setup lang="ts">
import type { AcceptableValue } from 'reka-ui'
import type { FindingStatus, FindingView } from '@/api/types'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Badge } from '@/components/ui/badge'
import { Field, FieldLabel } from '@/components/ui/field'
import { ScrollArea } from '@/components/ui/scroll-area'
import {
  Select,
  SelectContent,
  SelectGroup,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select'
import { Separator } from '@/components/ui/separator'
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

const open = defineModel<boolean>('open', { default: false })

const { finding } = defineProps<{
  finding: FindingView | null
}>()

const emit = defineEmits<{
  statusChange: [id: number, status: FindingStatus]
}>()

const settings = useSettingsStore()
const { t } = useTidecheckI18n()
const { findingStatusLabels } = useDomainLabels()

const STATUSES: readonly FindingStatus[] = ['OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED']

function onStatusUpdate(value: AcceptableValue): void {
  if (!finding || typeof value !== 'string') return
  emit('statusChange', finding.id, value as FindingStatus)
}
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-lg">
      <SheetHeader>
        <SheetTitle class="flex items-center gap-2 font-mono">
          {{ finding?.vulnId ?? t('findings.triageTitle') }}
        </SheetTitle>
        <SheetDescription>{{ t('findings.triageDescription') }}</SheetDescription>
      </SheetHeader>

      <ScrollArea v-if="finding" class="flex-1 px-4 pb-6">
        <div class="flex flex-col gap-5">
          <div class="flex flex-wrap items-center gap-2">
            <SeverityBadge :severity="finding.severity" />
            <Badge variant="secondary" class="font-mono">{{ finding.scanner }}</Badge>
            <Badge variant="outline" class="font-mono">
              {{ t('findings.scanJob') }} #{{ finding.scanJobId }}
            </Badge>
          </div>

          <dl class="grid grid-cols-2 gap-4 rounded-lg border border-border bg-muted/40 p-4 text-sm">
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

          <Field>
            <FieldLabel for="detail-finding-status">{{ t('findings.status') }}</FieldLabel>
            <Select :model-value="finding.status" @update:model-value="onStatusUpdate">
              <SelectTrigger
                id="detail-finding-status"
                class="w-full"
                :aria-label="t('findings.status')"
              >
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                <SelectGroup>
                  <SelectItem v-for="option in STATUSES" :key="option" :value="option">
                    {{ findingStatusLabels[option] }}
                  </SelectItem>
                </SelectGroup>
              </SelectContent>
            </Select>
          </Field>

          <FindingExplanationPanel
            v-if="settings.findingExplanationAvailable"
            :finding="finding"
            :can-explain="settings.findingExplanationAvailable"
          />

          <Separator />

          <div class="flex flex-col gap-2">
            <div class="flex items-center justify-between gap-2">
              <h3 class="text-sm font-semibold text-foreground">{{ t('findings.detail') }}</h3>
              <span class="text-xs text-muted-foreground">{{ t('findings.scannerOutputLabel') }}</span>
            </div>
            <p class="rounded-lg border border-border bg-muted/30 p-3 text-sm leading-relaxed whitespace-pre-wrap text-foreground">
              {{ finding.detail || t('findings.noDetail') }}
            </p>
          </div>
        </div>
      </ScrollArea>
    </SheetContent>
  </Sheet>
</template>

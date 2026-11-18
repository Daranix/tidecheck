<script setup lang="ts">
import { AlertCircle, Eye, Search as SearchIcon, ShieldAlert, X } from '@lucide/vue'
import { watchDebounced } from '@vueuse/core'
import type { AcceptableValue } from 'reka-ui'
import { computed, onMounted, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import type { FindingStatus, FindingView, Severity } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import FindingDetailSheet from '@/components/vulnerabilities/FindingDetailSheet.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import {
  Empty,
  EmptyContent,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { Field, FieldLabel } from '@/components/ui/field'
import {
  InputGroup,
  InputGroupAddon,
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
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n } from '@/i18n'
import { useDomainLabels } from '@/i18n/domain'
import { useFindingsStore } from '@/stores/findings'
import { useImagesStore } from '@/stores/images'

const ALL_SENTINEL = 'ALL'
const SEVERITIES: readonly Severity[] = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']
const STATUSES: readonly FindingStatus[] = ['OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED']

const findings = useFindingsStore()
const images = useImagesStore()
const route = useRoute()
const router = useRouter()
const { t } = useTidecheckI18n()
const { severityLabels, findingStatusLabels } = useDomainLabels()

const detailOpen = shallowRef(false)
const selectedFindingId = shallowRef<number | null>(null)

const selectedFinding = computed<FindingView | null>(
  () => findings.items.find((item) => item.id === selectedFindingId.value) ?? null,
)

const hasActiveFilters = computed(
  () => Boolean(findings.severity || findings.status || findings.imageId || findings.searchQuery.trim()),
)

function applyRouteFilters(): void {
  const sev = route.query.severity
  const st = route.query.status
  const img = route.query.imageId
  const q = route.query.q

  findings.severity =
    typeof sev === 'string' && SEVERITIES.includes(sev as Severity) ? (sev as Severity) : ''
  findings.status =
    typeof st === 'string' && STATUSES.includes(st as FindingStatus) ? (st as FindingStatus) : ''
  findings.imageId = typeof img === 'string' && Number(img) > 0 ? Number(img) : null
  findings.searchQuery = typeof q === 'string' ? q : ''
}

function syncRouteQuery(): void {
  const query: Record<string, string> = {}
  if (findings.severity) query.severity = findings.severity
  if (findings.status) query.status = findings.status
  if (findings.imageId) query.imageId = String(findings.imageId)
  if (findings.searchQuery.trim()) query.q = findings.searchQuery.trim()
  void router.replace({ query })
}

applyRouteFilters()

onMounted(() => {
  void images.load()
})

watch(
  () => [findings.severity, findings.status, findings.imageId] as const,
  () => {
    syncRouteQuery()
    void findings.load()
  },
  { immediate: true },
)

watchDebounced(
  () => findings.searchQuery,
  () => {
    syncRouteQuery()
  },
  { debounce: 250 },
)

function onSeverityFilter(value: AcceptableValue): void {
  findings.severity = value === ALL_SENTINEL || typeof value !== 'string' ? '' : (value as Severity)
}

function onStatusFilter(value: AcceptableValue): void {
  findings.status = value === ALL_SENTINEL || typeof value !== 'string' ? '' : (value as FindingStatus)
}

function onImageFilter(value: AcceptableValue): void {
  if (value === ALL_SENTINEL || typeof value !== 'string') {
    findings.imageId = null
    return
  }
  const numeric = Number(value)
  findings.imageId = Number.isFinite(numeric) && numeric > 0 ? numeric : null
}

function resetFilters(): void {
  findings.clearFilters()
}

function openDetails(finding: FindingView): void {
  selectedFindingId.value = finding.id
  detailOpen.value = true
}

async function changeStatus(id: number, next: FindingStatus): Promise<void> {
  try {
    await findings.setStatus(id, next)
    toast.success(t('findings.statusUpdated'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('findings.updateStatusFailed'))
  }
}

function onRowStatusChange(id: number, value: AcceptableValue): void {
  if (typeof value !== 'string') return
  void changeStatus(id, value as FindingStatus)
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader :title="t('findings.title')" :description="t('findings.description')" />

    <search>
      <div class="grid gap-4 rounded-xl border border-border bg-card p-4 sm:grid-cols-2 xl:grid-cols-[1fr_12rem_12rem_14rem_auto] xl:items-end">
        <Field>
          <FieldLabel for="findings-search">{{ t('findings.vulnerability') }}</FieldLabel>
          <InputGroup>
            <InputGroupAddon align="inline-start">
              <SearchIcon aria-hidden="true" />
            </InputGroupAddon>
            <InputGroupInput
              id="findings-search"
              v-model="findings.searchQuery"
              type="search"
              :placeholder="t('findings.searchPlaceholder')"
              autocapitalize="none"
              autocorrect="off"
              spellcheck="false"
            />
          </InputGroup>
        </Field>

        <Field>
          <FieldLabel for="filter-severity">{{ t('findings.severity') }}</FieldLabel>
          <Select
            :model-value="findings.severity || ALL_SENTINEL"
            @update:model-value="onSeverityFilter"
          >
            <SelectTrigger id="filter-severity" class="w-full" :aria-label="t('findings.severity')">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              <SelectGroup>
                <SelectItem :value="ALL_SENTINEL">{{ t('findings.all') }}</SelectItem>
                <SelectItem v-for="item in SEVERITIES" :key="item" :value="item">
                  {{ severityLabels[item] }}
                </SelectItem>
              </SelectGroup>
            </SelectContent>
          </Select>
        </Field>

        <Field>
          <FieldLabel for="filter-status">{{ t('findings.status') }}</FieldLabel>
          <Select
            :model-value="findings.status || ALL_SENTINEL"
            @update:model-value="onStatusFilter"
          >
            <SelectTrigger id="filter-status" class="w-full" :aria-label="t('findings.status')">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              <SelectGroup>
                <SelectItem :value="ALL_SENTINEL">{{ t('findings.all') }}</SelectItem>
                <SelectItem v-for="item in STATUSES" :key="item" :value="item">
                  {{ findingStatusLabels[item] }}
                </SelectItem>
              </SelectGroup>
            </SelectContent>
          </Select>
        </Field>

        <Field>
          <FieldLabel for="filter-image">{{ t('findings.imageFilter') }}</FieldLabel>
          <Select
            :model-value="findings.imageId ? String(findings.imageId) : ALL_SENTINEL"
            @update:model-value="onImageFilter"
          >
            <SelectTrigger id="filter-image" class="w-full" :aria-label="t('findings.imageFilter')">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              <SelectGroup>
                <SelectItem :value="ALL_SENTINEL">{{ t('findings.allImages') }}</SelectItem>
                <SelectItem v-for="image in images.items" :key="image.id" :value="String(image.id)">
                  {{ image.reference }}
                </SelectItem>
              </SelectGroup>
            </SelectContent>
          </Select>
        </Field>

        <Button
          v-if="hasActiveFilters"
          type="button"
          variant="outline"
          @click="resetFilters"
        >
          <X data-icon="inline-start" aria-hidden="true" />
          {{ t('findings.clearFilters') }}
        </Button>
      </div>
    </search>

    <Alert v-if="findings.error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ findings.error }}</AlertDescription>
    </Alert>

    <Card v-if="findings.loading && !findings.items.length">
      <TableSkeleton :rows="6" :columns="6" />
    </Card>

    <DataTableContainer
      v-else-if="findings.filteredItems.length"
      :aria-label="t('findings.title')"
    >
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>{{ t('findings.severity') }}</TableHead>
            <TableHead>{{ t('findings.vulnerability') }}</TableHead>
            <TableHead>{{ t('findings.component') }}</TableHead>
            <TableHead>{{ t('findings.scanner') }}</TableHead>
            <TableHead>{{ t('findings.created') }}</TableHead>
            <TableHead>{{ t('findings.status') }}</TableHead>
            <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          <TableRow
            v-for="finding in findings.filteredItems"
            :key="finding.id"
          >
            <TableCell>
              <SeverityBadge :severity="finding.severity" />
            </TableCell>
            <TableCell>
              <button
                type="button"
                class="font-mono text-xs font-medium text-foreground underline-offset-4 hover:text-primary hover:underline"
                @click="openDetails(finding)"
              >
                {{ finding.vulnId }}
              </button>
            </TableCell>
            <TableCell class="font-mono text-xs text-muted-foreground">
              {{ finding.component }}{{ finding.version ? `@${finding.version}` : '' }}
            </TableCell>
            <TableCell>
              <Badge variant="secondary" class="font-mono text-xs">{{ finding.scanner }}</Badge>
            </TableCell>
            <TableCell class="text-xs">
              <TimestampCell :value="finding.createdAt" mode="relative" />
            </TableCell>
            <TableCell>
              <Select
                :model-value="finding.status"
                @update:model-value="(value) => onRowStatusChange(finding.id, value)"
              >
                <SelectTrigger
                  size="sm"
                  class="w-32"
                  :aria-label="`${finding.vulnId} ${t('findings.status')}`"
                >
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem v-for="item in STATUSES" :key="item" :value="item">
                      {{ findingStatusLabels[item] }}
                    </SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
            </TableCell>
            <TableCell class="text-right">
              <Button
                type="button"
                variant="ghost"
                size="sm"
                :aria-label="t('findings.openDetails')"
                @click="openDetails(finding)"
              >
                <Eye data-icon="inline-start" aria-hidden="true" />
                {{ t('findings.detail') }}
              </Button>
            </TableCell>
          </TableRow>
        </TableBody>
      </Table>
    </DataTableContainer>

    <Empty v-else class="border border-dashed border-border bg-card py-12">
      <EmptyHeader>
        <EmptyMedia variant="icon">
          <ShieldAlert aria-hidden="true" />
        </EmptyMedia>
        <EmptyTitle>{{ t('findings.empty') }}</EmptyTitle>
      </EmptyHeader>
      <EmptyContent v-if="hasActiveFilters">
        <Button type="button" variant="outline" @click="resetFilters">
          {{ t('findings.clearFilters') }}
        </Button>
      </EmptyContent>
    </Empty>

    <FindingDetailSheet
      v-model:open="detailOpen"
      :finding="selectedFinding"
      @status-change="changeStatus"
    />
  </div>
</template>

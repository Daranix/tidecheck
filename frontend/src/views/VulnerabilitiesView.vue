<script setup lang="ts">
import {
  AlertCircle,
  Eye,
  RefreshCw,
  Search as SearchIcon,
  ShieldAlert,
  Sparkles,
  X,
} from '@lucide/vue'
import { useIntervalFn, watchDebounced } from '@vueuse/core'
import type { AcceptableValue } from 'reka-ui'
import { computed, onMounted, shallowRef, watch } from 'vue'
import { useRoute, useRouter, type LocationQuery } from 'vue-router'
import { toast } from 'vue-sonner'
import type {
  FindingStatus,
  FindingView,
  ImageScanOverviewView,
  ImageView,
  Severity,
} from '@/api/types'
import TriggerScanSheet from '@/components/images/TriggerScanSheet.vue'
import PageHeader from '@/components/PageHeader.vue'
import DonutChart, { type DonutSegment } from '@/components/charts/DonutChart.vue'
import HorizontalBarChart, { type HorizontalBarItem } from '@/components/charts/HorizontalBarChart.vue'
import ImageScanHistorySheet from '@/components/scans/ImageScanHistorySheet.vue'
import ImageScanTable from '@/components/scans/ImageScanTable.vue'
import ScanSummaryBar from '@/components/scans/ScanSummaryBar.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import SortableTableHead from '@/components/shared/SortableTableHead.vue'
import TablePagination from '@/components/shared/TablePagination.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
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
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import FindingDetailSheet from '@/components/vulnerabilities/FindingDetailSheet.vue'
import { usePagination } from '@/composables/usePagination'
import { useTidecheckI18n } from '@/i18n'
import { useDomainLabels } from '@/i18n/domain'
import {
  parseQueryDir,
  parseQueryPage,
  parseQuerySort,
  sortFindings,
  type FindingSort,
  type SortDirection,
} from '@/lib/imageSort'
import type { ScanFilter } from '@/lib/scanFilters'
import { useFindingsStore } from '@/stores/findings'
import { useImagesStore } from '@/stores/images'
import { useScansStore } from '@/stores/scans'
import { useSettingsStore } from '@/stores/settings'

const ALL_SENTINEL = 'ALL'
const SEVERITIES: readonly Severity[] = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']
const STATUSES: readonly FindingStatus[] = ['OPEN', 'TRIAGED', 'RESOLVED', 'IGNORED']

const SEVERITY_COLOR: Record<Severity, string> = {
  CRITICAL: 'var(--severity-critical)',
  HIGH: 'var(--severity-high)',
  MEDIUM: 'var(--severity-medium)',
  LOW: 'var(--severity-low)',
  INFO: 'var(--severity-info)',
  UNKNOWN: 'var(--severity-unknown)',
}

const FINDING_STATUS_COLOR: Record<FindingStatus, string> = {
  OPEN: 'var(--severity-critical)',
  TRIAGED: 'var(--status-warning)',
  RESOLVED: 'var(--status-success)',
  IGNORED: 'var(--muted-foreground)',
}

type VulnerabilityTab = 'findings' | 'images'

const findings = useFindingsStore()
const images = useImagesStore()
const scans = useScansStore()
const settings = useSettingsStore()
const route = useRoute()
const router = useRouter()
const { t, n } = useTidecheckI18n()
const { severityLabels, findingStatusLabels } = useDomainLabels()

const activeTab = shallowRef<VulnerabilityTab>(
  route.query.tab === 'images' ? 'images' : 'findings',
)
const detailOpen = shallowRef(false)
const selectedFindingId = shallowRef<number | null>(null)
const scanSheetOpen = shallowRef(false)
const scanTarget = shallowRef<Pick<ImageView, 'id' | 'reference' | 'architecture'> | null>(null)
const historyOpen = shallowRef(false)
const historyTarget = shallowRef<{ id: number; reference: string } | null>(null)
const scanFilter = shallowRef<ScanFilter>('all')

const selectedFinding = computed<FindingView | null>(
  () => findings.items.find((item) => item.id === selectedFindingId.value) ?? null,
)

const severityChartSegments = computed<DonutSegment[]>(() => {
  const counts = new Map<Severity, number>()
  for (const item of findings.filteredItems) {
    counts.set(item.severity, (counts.get(item.severity) ?? 0) + 1)
  }
  return SEVERITIES
    .map((sev) => ({
      id: sev,
      label: severityLabels.value[sev],
      value: counts.get(sev) ?? 0,
      color: SEVERITY_COLOR[sev],
    }))
    .filter((segment) => segment.value > 0)
})

const statusChartSegments = computed<DonutSegment[]>(() => {
  const counts = new Map<FindingStatus, number>()
  for (const item of findings.filteredItems) {
    counts.set(item.status, (counts.get(item.status) ?? 0) + 1)
  }
  return STATUSES
    .map((st) => ({
      id: st,
      label: findingStatusLabels.value[st],
      value: counts.get(st) ?? 0,
      color: FINDING_STATUS_COLOR[st],
    }))
    .filter((segment) => segment.value > 0)
})

const topComponentChartBars = computed<HorizontalBarItem[]>(() => {
  const grouped = new Map<string, Map<Severity, number>>()
  for (const item of findings.filteredItems) {
    let bySeverity = grouped.get(item.component)
    if (!bySeverity) {
      bySeverity = new Map<Severity, number>()
      grouped.set(item.component, bySeverity)
    }
    bySeverity.set(item.severity, (bySeverity.get(item.severity) ?? 0) + 1)
  }
  const bars: HorizontalBarItem[] = Array.from(grouped.entries()).map(([component, bySeverity]) => {
    let total = 0
    const segments = SEVERITIES
      .map((sev) => {
        const count = bySeverity.get(sev) ?? 0
        total += count
        return {
          id: sev,
          label: severityLabels.value[sev],
          value: count,
          color: SEVERITY_COLOR[sev],
        }
      })
      .filter((segment) => segment.value > 0)
    return { id: component, label: component, value: total, segments }
  })
  bars.sort((a, b) => b.value - a.value || a.label.localeCompare(b.label))
  return bars.slice(0, 5)
})

function toggleSeverityFromChart(id: string): void {
  const sev = id as Severity
  findings.severity = findings.severity === sev ? '' : sev
}

function toggleStatusFromChart(id: string): void {
  const st = id as FindingStatus
  findings.status = findings.status === st ? '' : st
}

function toggleComponentFromChart(id: string): void {
  findings.searchQuery = findings.searchQuery === id ? '' : id
}

const FINDING_SORTS: readonly FindingSort[] = [
  'vulnerability',
  'severity',
  'component',
  'scanner',
  'status',
  'created',
]

const findingSortBy = shallowRef<FindingSort>('severity')
const findingSortDir = shallowRef<SortDirection>('desc')

const sortedFilteredFindings = computed(() =>
  sortFindings(findings.filteredItems, findingSortBy.value, findingSortDir.value),
)

const serverFindingsTotal = computed(() =>
  findings.searchQuery.trim() ? sortedFilteredFindings.value.length : findings.totalItems,
)

const findingsPagination = usePagination(sortedFilteredFindings, 100, serverFindingsTotal)

function syncFindingStoreQuery(): void {
  findings.sortBy = findingSortBy.value
  findings.sortDir = findingSortDir.value
  findings.page = findingsPagination.page.value
  findings.pageSize = findingsPagination.pageSize.value
}

function toggleFindingSort(column: FindingSort): void {
  if (findingSortBy.value === column) {
    findingSortDir.value = findingSortDir.value === 'asc' ? 'desc' : 'asc'
  } else {
    findingSortBy.value = column
    findingSortDir.value = column === 'severity' || column === 'created' ? 'desc' : 'asc'
  }
  findingsPagination.page.value = 1
  syncFindingStoreQuery()
}

function onFindingsPageChange(nextPage: number): void {
  findingsPagination.page.value = nextPage
  syncFindingStoreQuery()
}

const hasActiveFilters = computed(
  () => Boolean(findings.severity || findings.status || findings.imageId || findings.searchQuery.trim()),
)

function applyRouteFilters(): void {
  const sev = route.query.severity
  const st = route.query.status
  const img = route.query.imageId
  const q = route.query.q
  const sort = route.query.sortBy
  const dir = route.query.sortDir
  const pg = route.query.page

  findings.severity =
    typeof sev === 'string' && SEVERITIES.includes(sev as Severity) ? (sev as Severity) : ''
  findings.status =
    typeof st === 'string' && STATUSES.includes(st as FindingStatus) ? (st as FindingStatus) : ''
  findings.imageId = typeof img === 'string' && Number(img) > 0 ? Number(img) : null
  findings.searchQuery = typeof q === 'string' ? q : ''

  if (typeof sort === 'string') {
    const resolvedSort = parseQuerySort(sort, FINDING_SORTS, findingSortBy.value)
    findings.sortBy = resolvedSort
    findingSortBy.value = resolvedSort
  }
  if (typeof dir === 'string') {
    const resolvedDir = parseQueryDir(dir, findingSortDir.value)
    findings.sortDir = resolvedDir
    findingSortDir.value = resolvedDir
  }
  if (typeof pg === 'string' && Number(pg) > 0) {
    const parsedPage = parseQueryPage(pg, 1)
    findings.page = parsedPage
    findings.pageSize = findingsPagination.pageSize.value
    findingsPagination.page.value = parsedPage
  }
}

function syncRouteQuery(): void {
  const query: Record<string, string> = {}
  if (activeTab.value === 'images') query.tab = 'images'
  if (findings.severity) query.severity = findings.severity
  if (findings.status) query.status = findings.status
  if (findings.imageId) query.imageId = String(findings.imageId)
  if (findings.searchQuery.trim()) query.q = findings.searchQuery.trim()
  if (findings.sortBy) query.sortBy = findings.sortBy
  if (findings.sortDir) query.sortDir = findings.sortDir
  if (findings.page !== null && findings.page > 0) query.page = String(findings.page)
  void router.replace({ query })
}

function syncTabQuery(): void {
  const desired = activeTab.value === 'images' ? 'images' : undefined
  if ((route.query.tab ?? undefined) === desired) return

  const query: LocationQuery = { ...route.query }
  if (desired) query.tab = desired
  else delete query.tab
  void router.replace({ query })
}

applyRouteFilters()

onMounted(() => {
  void images.load()
  if (activeTab.value === 'images') {
    void scans.load()
  }
})

watch(
  () => [
    findings.severity,
    findings.status,
    findings.imageId,
    findings.sortBy,
    findings.sortDir,
    findings.page,
    findings.pageSize,
  ] as const,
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

watch(activeTab, (tab) => {
  syncTabQuery()
  if (tab === 'images') {
    void scans.load()
  }
})

watch(
  () => route.query.tab,
  (tab) => {
    const next: VulnerabilityTab = tab === 'images' ? 'images' : 'findings'
    if (next !== activeTab.value) {
      activeTab.value = next
    }
  },
)

const { pause: pausePolling, resume: resumePolling } = useIntervalFn(
  () => {
    void scans.load()
  },
  10_000,
  { immediate: false },
)

watch(
  () => scans.hasActiveJob,
  (active) => {
    if (active) resumePolling()
    else pausePolling()
  },
  { immediate: true },
)

function onTabChange(value: AcceptableValue): void {
  activeTab.value = value === 'images' ? 'images' : 'findings'
}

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

function explainFinding(finding: FindingView): void {
  openDetails(finding)
  void findings.explain(finding.id)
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

function refreshOverview(): void {
  void scans.load()
}

function openHistory(row: ImageScanOverviewView): void {
  historyTarget.value = { id: row.imageId, reference: row.reference }
  historyOpen.value = true
}

function openScanSheet(row: ImageScanOverviewView): void {
  scanTarget.value = {
    id: row.imageId,
    reference: row.reference,
    architecture: row.architecture,
  }
  scanSheetOpen.value = true
}

function onScanQueued(): void {
  void scans.load()
  void findings.load()
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader
      :title="t('findings.title')"
      :description="activeTab === 'images' ? t('scans.imagesDescription') : t('findings.description')"
    >
      <template v-if="activeTab === 'images'" #actions>
        <Button
          type="button"
          variant="outline"
          :disabled="scans.overviewLoading"
          @click="refreshOverview"
        >
          <RefreshCw data-icon="inline-start" aria-hidden="true" />
          {{ t('scans.refresh') }}
        </Button>
      </template>
    </PageHeader>

    <Tabs
      :model-value="activeTab"
      class="flex flex-col gap-6"
      @update:model-value="onTabChange"
    >
      <TabsList>
        <TabsTrigger value="findings">{{ t('scans.tabFindings') }}</TabsTrigger>
        <TabsTrigger value="images">{{ t('scans.tabImages') }}</TabsTrigger>
      </TabsList>

      <TabsContent value="findings" class="flex flex-col gap-6">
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

        <section
          v-if="findings.filteredItems.length"
          class="grid gap-4 lg:grid-cols-3"
        >
          <Card>
            <CardHeader>
              <CardTitle class="text-sm font-medium">{{ t('findings.chartBySeverity') }}</CardTitle>
            </CardHeader>
            <CardContent>
              <DonutChart
                :segments="severityChartSegments"
                :center-value="n(findings.filteredItems.length, 'integer')"
                :center-label="t('dashboard.totalFindings')"
                :aria-label="t('findings.chartBySeverity')"
                @select="toggleSeverityFromChart"
              />
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle class="text-sm font-medium">{{ t('findings.chartByStatus') }}</CardTitle>
            </CardHeader>
            <CardContent>
              <DonutChart
                :segments="statusChartSegments"
                :center-value="n(findings.filteredItems.length, 'integer')"
                :center-label="t('dashboard.totalFindings')"
                :aria-label="t('findings.chartByStatus')"
                @select="toggleStatusFromChart"
              />
            </CardContent>
          </Card>

          <Card>
            <CardHeader>
              <CardTitle class="text-sm font-medium">{{ t('findings.chartTopComponents') }}</CardTitle>
            </CardHeader>
            <CardContent>
              <HorizontalBarChart
                :items="topComponentChartBars"
                :aria-label="t('findings.chartTopComponents')"
                @select="toggleComponentFromChart"
              />
            </CardContent>
          </Card>
        </section>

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
                <SortableTableHead
                  :label="t('findings.severity')"
                  :active="findingSortBy === 'severity'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('severity')"
                />
                <SortableTableHead
                  :label="t('findings.vulnerability')"
                  :active="findingSortBy === 'vulnerability'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('vulnerability')"
                />
                <SortableTableHead
                  :label="t('findings.component')"
                  :active="findingSortBy === 'component'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('component')"
                />
                <SortableTableHead
                  :label="t('findings.scanner')"
                  :active="findingSortBy === 'scanner'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('scanner')"
                />
                <SortableTableHead
                  :label="t('findings.created')"
                  :active="findingSortBy === 'created'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('created')"
                />
                <SortableTableHead
                  :label="t('findings.status')"
                  :active="findingSortBy === 'status'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('status')"
                />
                <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow
                v-for="finding in findingsPagination.paginatedItems.value"
                :key="finding.id"
                class="cursor-pointer"
                @click="openDetails(finding)"
              >
                <TableCell>
                  <SeverityBadge :severity="finding.severity" />
                </TableCell>
                <TableCell>
                  <button
                    type="button"
                    class="font-mono text-xs font-medium text-foreground underline-offset-4 hover:text-primary hover:underline"
                    @click.stop="openDetails(finding)"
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
                <TableCell @click.stop>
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
                <TableCell class="text-right" @click.stop>
                  <div class="flex justify-end gap-1">
                    <Button
                      v-if="settings.findingExplanationAvailable"
                      type="button"
                      variant="ghost"
                      size="sm"
                      :aria-label="`${t('findings.explain')} ${finding.vulnId}`"
                      @click="explainFinding(finding)"
                    >
                      <Sparkles data-icon="inline-start" aria-hidden="true" />
                      {{ t('findings.explain') }}
                    </Button>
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
                  </div>
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </DataTableContainer>

        <TablePagination
          v-if="findings.filteredItems.length"
          :page="findingsPagination.page.value"
          v-model:page-size="findingsPagination.pageSize.value"
          :total-items="findingsPagination.totalItems.value"
          :total-pages="findingsPagination.totalPages.value"
          @update:page="onFindingsPageChange"
        />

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
      </TabsContent>

      <TabsContent value="images" class="flex flex-col gap-4">
        <Alert v-if="scans.overviewError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ scans.overviewError }}</AlertDescription>
        </Alert>

        <ScanSummaryBar v-model:filter="scanFilter" :items="scans.overview" />

        <ImageScanTable
          :items="scans.overview"
          :loading="scans.overviewLoading"
          :filter="scanFilter"
          @history="openHistory"
          @scan="openScanSheet"
        />
      </TabsContent>
    </Tabs>

    <FindingDetailSheet
      v-model:open="detailOpen"
      :finding="selectedFinding"
      @status-change="changeStatus"
    />

    <TriggerScanSheet
      v-model:open="scanSheetOpen"
      :image="scanTarget"
      @queued="onScanQueued"
    />

    <ImageScanHistorySheet v-model:open="historyOpen" :image="historyTarget" />
  </div>
</template>

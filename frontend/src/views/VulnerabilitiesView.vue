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
import { storeToRefs } from 'pinia'
import { computed, onMounted, shallowRef, watch } from 'vue'
import { RouterLink, useRoute, useRouter, type LocationQuery } from 'vue-router'
import { apiFetch } from '@/api/client'
import type {
  CodeFindingView,
  FindingView,
  ImageScanOverviewView,
  ImageView,
  PageView,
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
import { useListData } from '@/composables/useListData'
import { useListQuery } from '@/composables/useListQuery'
import { useTidecheckI18n } from '@/i18n'
import { useDomainLabels } from '@/i18n/domain'
import {
  type FindingSort,
} from '@/lib/imageSort'
import type { ScanFilter } from '@/lib/scanFilters'
import { useFindingsStore } from '@/stores/findings'
import { useImagesStore } from '@/stores/images'
import { useScansStore } from '@/stores/scans'
import { useSettingsStore } from '@/stores/settings'

const ALL_SENTINEL = 'ALL'
const SEVERITIES: readonly Severity[] = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']

const SEVERITY_COLOR: Record<Severity, string> = {
  CRITICAL: 'var(--severity-critical)',
  HIGH: 'var(--severity-high)',
  MEDIUM: 'var(--severity-medium)',
  LOW: 'var(--severity-low)',
  INFO: 'var(--severity-info)',
  UNKNOWN: 'var(--severity-unknown)',
}

type VulnerabilityTab = 'findings' | 'images'
type FindingSource = 'CONTAINER' | 'CODE'

const findings = useFindingsStore()
const images = useImagesStore()
const scans = useScansStore()
const settings = useSettingsStore()
const route = useRoute()
const router = useRouter()
const { t, n } = useTidecheckI18n()
const { severityLabels } = useDomainLabels()

const activeTab = shallowRef<VulnerabilityTab>(
  route.query.tab === 'images' ? 'images' : 'findings',
)
const findingSource = shallowRef<FindingSource>('CONTAINER')
const detailOpen = shallowRef(false)
const selectedFindingId = shallowRef<number | null>(null)
const selectedCodeFindingId = shallowRef<number | null>(null)
const codeFindings = shallowRef<CodeFindingView[]>([])
const codeFindingsLoading = shallowRef(false)
const codeFindingsError = shallowRef<string | null>(null)
const codeFindingsPage = shallowRef(1)
const codeFindingsPageSize = shallowRef(100)
const codeFindingsTotalItems = shallowRef(0)
const codeFindingsTotalPages = shallowRef(1)
const scanSheetOpen = shallowRef(false)
const scanTarget = shallowRef<Pick<ImageView, 'id' | 'reference' | 'architecture'> | null>(null)
const historyOpen = shallowRef(false)
const historyTarget = shallowRef<{ id: number; reference: string } | null>(null)
const scanFilter = shallowRef<ScanFilter>('all')

const selectedFinding = computed<FindingView | CodeFindingView | null>(() => {
  if (selectedCodeFindingId.value !== null) {
    return codeFindings.value.find((item) => item.id === selectedCodeFindingId.value) ?? null
  }
  return findings.items.find((item) => item.id === selectedFindingId.value) ?? null
})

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

const listQuery = useListQuery({
  sorts: FINDING_SORTS,
  defaultSort: 'severity',
  defaultDir: 'desc',
  searchable: true,
  directionFor: (column) =>
    column === 'severity' || column === 'created' ? 'desc' : 'asc',
})
const { sortBy: findingSortBy, sortDir: findingSortDir, page: findingsPage, pageSize: findingsPageSize, search: findingsSearch } = listQuery

const findingsState = storeToRefs(findings)
applyRouteFilters()
useListData(
  listQuery,
  {
    pageData: findingsState.pageData,
    loading: findingsState.loading,
    status: findingsState.loadStatus,
    error: findingsState.error,
    refresh: findings.refresh,
    clear: findings.clear,
  },
  {
    load: (params) => findings.loadWithQuery(params),
  },
)

function toggleFindingSort(column: FindingSort): void {
  listQuery.setSort(column)
}

function onFindingsPageChange(nextPage: number): void {
  listQuery.setPage(nextPage)
}

let codeFindingsRequestId = 0

async function loadCodeFindings(): Promise<void> {
  const requestId = ++codeFindingsRequestId
  const params = new URLSearchParams({
    page: String(codeFindingsPage.value),
    size: String(codeFindingsPageSize.value),
  })
  if (findings.severity) params.set('severity', findings.severity)
  if (findings.status) params.set('status', findings.status)
  if (findings.searchQuery.trim()) params.set('q', findings.searchQuery.trim())

  codeFindingsLoading.value = true
  codeFindingsError.value = null
  try {
    const result = await apiFetch<PageView<CodeFindingView>>(`/code-findings?${params.toString()}`)
    if (requestId !== codeFindingsRequestId) return
    codeFindings.value = result.items
    codeFindingsTotalItems.value = result.totalItems
    codeFindingsTotalPages.value = result.totalPages
    codeFindingsPage.value = result.page
    codeFindingsPageSize.value = result.size
  } catch (cause) {
    if (requestId === codeFindingsRequestId) {
      codeFindingsError.value = cause instanceof Error ? cause.message : String(cause)
    }
  } finally {
    if (requestId === codeFindingsRequestId) codeFindingsLoading.value = false
  }
}

function onFindingSourceChange(value: AcceptableValue): void {
  findingSource.value = value === 'CODE' ? 'CODE' : 'CONTAINER'
  codeFindingsPage.value = 1
}

const hasActiveFilters = computed(
  () => Boolean(findings.severity || findings.status || findings.imageId || findings.searchQuery.trim()),
)

function applyRouteFilters(): void {
  const sev = route.query.severity
  const img = route.query.imageId
  const status = route.query.status

  findings.severity =
    typeof sev === 'string' && SEVERITIES.includes(sev as Severity) ? (sev as Severity) : ''
  findings.status =
    typeof status === 'string' ? status as typeof findings.status : ''
  findings.imageId = typeof img === 'string' && Number(img) > 0 ? Number(img) : null
}

function syncRouteQuery(): void {
  const query: LocationQuery = { ...route.query }
  if (activeTab.value === 'images') query.tab = 'images'
  else delete query.tab
  if (findings.severity) query.severity = findings.severity
  else delete query.severity
  if (findings.status) query.status = findings.status
  else delete query.status
  if (findings.imageId) query.imageId = String(findings.imageId)
  else delete query.imageId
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

watch(
  () => [route.query.severity, route.query.status, route.query.imageId] as const,
  () => {
    applyRouteFilters()
  },
)

const findingsSearchInput = shallowRef(findingsSearch.value)

watch(
  findingsSearch,
  (value) => {
    if (value !== findingsSearchInput.value) findingsSearchInput.value = value
  },
)

onMounted(() => {
  void images.load()
  if (activeTab.value === 'images') {
    void scans.load()
  }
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
  findingsSearchInput,
  (value) => listQuery.setSearch(value),
  { debounce: 250 },
)

watch(
  [
    findingSource,
    codeFindingsPage,
    codeFindingsPageSize,
    () => findings.severity,
    () => findings.status,
    () => findings.searchQuery,
  ],
  ([source]) => {
    if (source === 'CODE') void loadCodeFindings()
  },
  { immediate: true },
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

function onImageFilter(value: AcceptableValue): void {
  if (value === ALL_SENTINEL || typeof value !== 'string') {
    findings.imageId = null
    return
  }
  const numeric = Number(value)
  findings.imageId = Number.isFinite(numeric) && numeric > 0 ? numeric : null
}

function resetFilters(): void {
  findings.severity = ''
  findings.status = ''
  findings.imageId = null
  listQuery.setSearch('')
  listQuery.setPage(1)
}

function openDetails(finding: FindingView): void {
  findingSource.value = 'CONTAINER'
  selectedFindingId.value = finding.id
  selectedCodeFindingId.value = null
  detailOpen.value = true
  if (String(route.query.findingId ?? '') !== String(finding.id)) {
    const query: LocationQuery = { ...route.query }
    delete query.codeFindingId
    void router.replace({
      query: { ...query, findingId: String(finding.id) },
    })
  }
}

function openCodeDetails(finding: CodeFindingView): void {
  findingSource.value = 'CODE'
  selectedCodeFindingId.value = finding.id
  selectedFindingId.value = null
  detailOpen.value = true
  if (String(route.query.codeFindingId ?? '') !== String(finding.id)) {
    const query: LocationQuery = { ...route.query }
    delete query.findingId
    void router.replace({
      query: { ...query, codeFindingId: String(finding.id) },
    })
  }
}

watch(
  [() => route.query.findingId, () => findings.items],
  ([findingId]) => {
    if (typeof findingId !== 'string') return
    const id = Number(findingId)
    const finding = findings.items.find((item) => item.id === id)
    if (finding) openDetails(finding)
  },
)

watch(
  [() => route.query.codeFindingId, codeFindings],
  ([findingId]) => {
    if (typeof findingId !== 'string') return
    const id = Number(findingId)
    const finding = codeFindings.value.find((item) => item.id === id)
    if (finding) openCodeDetails(finding)
  },
)

watch(detailOpen, (open) => {
  if (!open && (route.query.findingId || route.query.codeFindingId)) {
    const query: LocationQuery = { ...route.query }
    delete query.findingId
    delete query.codeFindingId
    void router.replace({ query })
  }
})

function explainFinding(finding: FindingView): void {
  openDetails(finding)
  void findings.explain(finding.id)
}

function onCodeFindingStatusChange(): void {
  void loadCodeFindings()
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
          <div class="grid gap-4 rounded-xl border border-border bg-card p-4 sm:grid-cols-2 xl:grid-cols-[12rem_1fr_12rem_12rem_14rem_auto] xl:items-end">
            <Field>
              <FieldLabel for="filter-finding-source">{{ t('findings.sourceFilter') }}</FieldLabel>
              <Select
                :model-value="findingSource"
                @update:model-value="onFindingSourceChange"
              >
                <SelectTrigger
                  id="filter-finding-source"
                  class="w-full"
                  :aria-label="t('findings.sourceFilter')"
                >
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectGroup>
                    <SelectItem value="CONTAINER">{{ t('findings.containerSource') }}</SelectItem>
                    <SelectItem value="CODE">{{ t('findings.codeSource') }}</SelectItem>
                  </SelectGroup>
                </SelectContent>
              </Select>
            </Field>

            <Field>
              <FieldLabel for="findings-search">{{ t('findings.vulnerability') }}</FieldLabel>
              <InputGroup>
                <InputGroupAddon align="inline-start">
                  <SearchIcon aria-hidden="true" />
                </InputGroupAddon>
                <InputGroupInput
                  id="findings-search"
                  v-model="findingsSearchInput"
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

            <Field v-if="findingSource === 'CONTAINER'">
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
          v-if="findingSource === 'CONTAINER' && findings.filteredItems.length"
          class="grid gap-4 lg:grid-cols-2"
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

        <Alert v-if="findingSource === 'CONTAINER' && findings.error" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ findings.error }}</AlertDescription>
        </Alert>

        <Alert v-if="findingSource === 'CODE' && codeFindingsError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ codeFindingsError }}</AlertDescription>
        </Alert>

        <Card v-if="findingSource === 'CONTAINER' && findings.loading && !findings.items.length">
          <TableSkeleton :rows="6" :columns="6" />
        </Card>
        <Card v-else-if="findingSource === 'CODE' && codeFindingsLoading && !codeFindings.length">
          <TableSkeleton :rows="6" :columns="6" />
        </Card>

        <DataTableContainer
          v-if="findingSource === 'CONTAINER' && findings.filteredItems.length"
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
                  <RouterLink
                    :to="{ name: 'vulnerabilities', query: { ...route.query, findingId: String(finding.id) } }"
                    class="cursor-pointer font-mono text-xs font-medium text-foreground underline-offset-4 hover:text-primary hover:underline"
                    @click="openDetails(finding)"
                  >
                    {{ finding.vulnId }}
                  </RouterLink>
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
          v-if="findingSource === 'CONTAINER' && findings.filteredItems.length"
          :page="findingsPage"
          :page-size="findingsPageSize"
          :total-items="findings.totalItems"
          :total-pages="findings.totalPages"
          @update:page="onFindingsPageChange"
          @update:page-size="(size) => listQuery.setPageSize(size)"
        />

        <DataTableContainer
          v-if="findingSource === 'CODE' && codeFindings.length"
          :aria-label="t('findings.title')"
        >
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>{{ t('findings.severity') }}</TableHead>
                <TableHead>{{ t('findings.ruleId') }}</TableHead>
                <TableHead>{{ t('findings.repository') }}</TableHead>
                <TableHead>{{ t('findings.fileLocation') }}</TableHead>
                <TableHead>{{ t('findings.status') }}</TableHead>
                <TableHead>{{ t('findings.created') }}</TableHead>
                <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-for="finding in codeFindings" :key="finding.id">
                <TableCell>
                  <SeverityBadge :severity="finding.severity" />
                </TableCell>
                <TableCell>
                  <div class="flex flex-col items-start gap-1">
                    <Badge variant="secondary">{{ t('findings.codeSource') }}</Badge>
                    <RouterLink
                      :to="{ name: 'vulnerabilities', query: { ...route.query, codeFindingId: String(finding.id) } }"
                      class="cursor-pointer font-mono text-xs font-medium text-foreground underline-offset-4 hover:text-primary hover:underline"
                      @click="openCodeDetails(finding)"
                    >
                      {{ finding.ruleId }}
                    </RouterLink>
                  </div>
                </TableCell>
                <TableCell class="text-sm">{{ finding.codeRepositoryName }}</TableCell>
                <TableCell class="font-mono text-xs text-muted-foreground">
                  {{ finding.filePath }}:{{ finding.startLine }}<template v-if="finding.endLine !== finding.startLine">–{{ finding.endLine }}</template>
                </TableCell>
                <TableCell>
                  <Badge variant="outline">{{ finding.status }}</Badge>
                </TableCell>
                <TableCell class="text-xs">
                  <TimestampCell :value="finding.createdAt" mode="relative" />
                </TableCell>
                <TableCell class="text-right" @click.stop>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    :aria-label="t('findings.openDetails')"
                    @click="openCodeDetails(finding)"
                  >
                    <Eye data-icon="inline-start" aria-hidden="true" />
                    {{ t('findings.detail') }}
                  </Button>
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </DataTableContainer>

        <TablePagination
          v-if="findingSource === 'CODE' && codeFindings.length"
          v-model:page="codeFindingsPage"
          v-model:page-size="codeFindingsPageSize"
          :total-items="codeFindingsTotalItems"
          :total-pages="codeFindingsTotalPages"
        />

        <Empty
          v-if="findingSource === 'CONTAINER' && !findings.loading && !findings.filteredItems.length"
          class="border border-dashed border-border bg-card py-12"
        >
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
        <Empty
          v-else-if="findingSource === 'CODE' && !codeFindingsLoading && !codeFindingsError && !codeFindings.length"
          class="border border-dashed border-border bg-card py-12"
        >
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
      @code-status-change="onCodeFindingStatusChange"
    />

    <TriggerScanSheet
      v-model:open="scanSheetOpen"
      :image="scanTarget"
      @queued="onScanQueued"
    />

    <ImageScanHistorySheet v-model:open="historyOpen" :image="historyTarget" />
  </div>
</template>

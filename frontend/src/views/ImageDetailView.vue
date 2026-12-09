<script setup lang="ts">
import {
  AlertCircle,
  ArrowLeft,
  Container,
  Download,
  History,
  Play,
  ShieldAlert,
  ShieldX,
  Sparkles,
  Terminal,
  Trash2,
  X,
} from '@lucide/vue'
import { computed, onMounted, shallowRef, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { toast } from 'vue-sonner'
import { apiFetch } from '@/api/client'
import { downloadScanReport, REPORT_TYPES, type ReportType } from '@/api/reports'
import {
  normalizePageView,
  type FindingStatus,
  type FindingView,
  type ImageView,
  type JobView,
  type PageView,
  type Severity,
} from '@/api/types'
import DonutChart, { type DonutSegment } from '@/components/charts/DonutChart.vue'
import HorizontalBarChart, { type HorizontalBarItem } from '@/components/charts/HorizontalBarChart.vue'
import TriggerScanSheet from '@/components/images/TriggerScanSheet.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import ScanDiagnostics from '@/components/shared/ScanDiagnostics.vue'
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
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { Empty, EmptyHeader, EmptyMedia, EmptyTitle } from '@/components/ui/empty'
import { Skeleton } from '@/components/ui/skeleton'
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
import { useAsyncData } from '@/composables/useAsyncData'
import { usePagination } from '@/composables/usePagination'
import { useTidecheckI18n, type MessageKey } from '@/i18n'
import { useScanLogs } from '@/composables/useScanLogs'
import { useDomainLabels } from '@/i18n/domain'
import {
  buildListQueryString,
  parseQueryDir,
  parseQueryPage,
  parseQuerySort,
  sortFindings,
  sortJobs,
  type FindingSort,
  type JobSort,
  type ListQueryParams,
  type SortDirection,
} from '@/lib/imageSort'
import { formatCompactDuration } from '@/lib/date'
import { useFindingsStore } from '@/stores/findings'
import { useImagesStore } from '@/stores/images'
import { useScansStore } from '@/stores/scans'
import { useSettingsStore } from '@/stores/settings'

const SCAN_SORTS: readonly JobSort[] = [
  'id',
  'status',
  'scanners',
  'started',
  'duration',
  'trigger',
  'failureReason',
]
const FINDING_SORTS: readonly FindingSort[] = [
  'vulnerability',
  'severity',
  'component',
  'scanner',
  'status',
  'created',
]

const route = useRoute()
const router = useRouter()
const findings = useFindingsStore()
const images = useImagesStore()
const scans = useScansStore()
const settings = useSettingsStore()
const { t, n, locale } = useTidecheckI18n()
const { severityLabels, findingStatusLabels } = useDomainLabels()

const imageId = computed(() => String(route.params.id))
const image = computed<ImageView | null>(
  () => images.items.find((item) => item.id === imageId.value) ?? null,
)

const activeTab = shallowRef<'scans' | 'vulnerabilities'>(
  route?.query?.tab === 'vulnerabilities' ? 'vulnerabilities' : 'scans',
)
const scanSheetOpen = shallowRef(false)
const clearingHistory = shallowRef(false)
const selectedScanId = shallowRef<string | null>(null)
const downloadingReport = shallowRef<ReportType | null>(null)

const REPORT_TYPE_LABELS: Record<ReportType, MessageKey> = {
  executive: 'reports.types.executive',
  technical: 'reports.types.technical',
  combined: 'reports.types.combined',
}

const findingsTotalItems = shallowRef(0)

const findingsResource = useAsyncData<
  PageView<FindingView> | FindingView[],
  FindingView[],
  [id: string, params?: ListQueryParams]
>(
  ({ signal }, id, params) => {
    const qs = buildListQueryString(params).replace(/^\?/, '&')
    return apiFetch<PageView<FindingView> | FindingView[]>(
      `/findings?imageId=${id}${qs}`,
      { signal },
    )
  },
  {
    default: () => [] as FindingView[],
    transform: (raw) => {
      const pageView = normalizePageView(raw)
      findingsTotalItems.value = pageView.totalItems
      return pageView.items
    },
    immediate: false,
    resetOnExecute: true,
  },
)

const selectedScan = computed<JobView | null>(
  () => scans.history.find((job) => job.id === selectedScanId.value) ?? null,
)

const hasInitialScanQuery = Boolean(
  route?.query?.scanSortBy || route?.query?.scanSortDir || route?.query?.scanPage,
)
const scanSortBy = shallowRef<JobSort>(parseQuerySort(route?.query?.scanSortBy, SCAN_SORTS, 'id'))
const scanSortDir = shallowRef<SortDirection>(parseQueryDir(route?.query?.scanSortDir, 'desc'))

const sortedScans = computed(() =>
  sortJobs(scans.history, scanSortBy.value, scanSortDir.value),
)

const hasInitialFindingQuery = Boolean(
  route?.query?.sortBy || route?.query?.sortDir || route?.query?.page,
)
const findingSortBy = shallowRef<FindingSort>(
  parseQuerySort(route?.query?.sortBy, FINDING_SORTS, 'severity'),
)
const findingSortDir = shallowRef<SortDirection>(parseQueryDir(route?.query?.sortDir, 'desc'))

const sortedFindings = computed(() =>
  sortFindings(findingsResource.data.value, findingSortBy.value, findingSortDir.value),
)

const selectedScanFindings = computed(() =>
  selectedScanId.value === null
    ? []
    : sortedFindings.value.filter((f) => f.scanJobId === selectedScanId.value),
)

const totalScans = computed(() => Math.max(scans.history.length, scans.historyTotalItems))
const scansPagination = usePagination(
  sortedScans,
  100,
  computed(() => scans.historyTotalItems),
)
const findingsPagination = usePagination(sortedFindings, 100, findingsTotalItems)

scansPagination.page.value = parseQueryPage(route?.query?.scanPage, 1)
findingsPagination.page.value = parseQueryPage(route?.query?.page, 1)

function buildScanParams(): ListQueryParams {
  return {
    sortBy: scanSortBy.value,
    sortDir: scanSortDir.value,
    page: scansPagination.page.value,
    size: scansPagination.pageSize.value,
  }
}

function buildFindingParams(): ListQueryParams {
  return {
    sortBy: findingSortBy.value,
    sortDir: findingSortDir.value,
    page: findingsPagination.page.value,
    size: findingsPagination.pageSize.value,
  }
}

const findingDetailOpen = shallowRef(false)
const selectedFindingId = shallowRef<string | null>(null)
const selectedFinding = computed<FindingView | null>(
  () => findingsResource.data.value.find((item) => item.id === selectedFindingId.value) ?? null,
)

function openFindingDetails(finding: FindingView): void {
  selectedFindingId.value = finding.id
  findingDetailOpen.value = true
}

function explainFinding(finding: FindingView): void {
  openFindingDetails(finding)
  void findings.explain(finding.id)
}

async function changeFindingStatus(id: string, next: FindingStatus): Promise<void> {
  try {
    await apiFetch<void>(`/findings/${id}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status: next }),
    })
    if (imageId.value) {
      await findingsResource.execute(imageId.value, buildFindingParams())
    }
    toast.success(t('findings.statusUpdated'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('findings.updateStatusFailed'))
  }
}

function syncScanRouteAndFetch(): void {
  void router?.replace({
    query: {
      ...(route?.query ?? {}),
      scanSortBy: scanSortBy.value,
      scanSortDir: scanSortDir.value,
      scanPage: String(scansPagination.page.value),
    },
  })
  if (imageId.value) {
    void scans.loadHistory(imageId.value, buildScanParams())
  }
}

function syncFindingRouteAndFetch(): void {
  void router?.replace({
    query: {
      ...(route?.query ?? {}),
      sortBy: findingSortBy.value,
      sortDir: findingSortDir.value,
      page: String(findingsPagination.page.value),
    },
  })
  if (imageId.value) {
    void findingsResource.execute(imageId.value, buildFindingParams())
  }
}

function toggleScanSort(column: JobSort): void {
  if (scanSortBy.value === column) {
    scanSortDir.value = scanSortDir.value === 'asc' ? 'desc' : 'asc'
  } else {
    scanSortBy.value = column
    scanSortDir.value =
      column === 'id' || column === 'started' || column === 'duration' ? 'desc' : 'asc'
  }
  scansPagination.page.value = 1
  syncScanRouteAndFetch()
}

function onScanPageChange(nextPage: number): void {
  scansPagination.page.value = nextPage
  syncScanRouteAndFetch()
}

function toggleFindingSort(column: FindingSort): void {
  if (findingSortBy.value === column) {
    findingSortDir.value = findingSortDir.value === 'asc' ? 'desc' : 'asc'
  } else {
    findingSortBy.value = column
    findingSortDir.value = column === 'severity' || column === 'created' ? 'desc' : 'asc'
  }
  findingsPagination.page.value = 1
  syncFindingRouteAndFetch()
}

function onFindingPageChange(nextPage: number): void {
  findingsPagination.page.value = nextPage
  syncFindingRouteAndFetch()
}

const SEVERITY_ORDER: readonly Severity[] = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO', 'UNKNOWN']

const SEVERITY_COLOR: Record<Severity, string> = {
  CRITICAL: 'var(--severity-critical)',
  HIGH: 'var(--severity-high)',
  MEDIUM: 'var(--severity-medium)',
  LOW: 'var(--severity-low)',
  INFO: 'var(--severity-info)',
  UNKNOWN: 'var(--severity-unknown)',
}

const findingSeveritySegments = computed<DonutSegment[]>(() => {
  const counts = new Map<Severity, number>()
  for (const finding of findingsResource.data.value) {
    counts.set(finding.severity, (counts.get(finding.severity) ?? 0) + 1)
  }
  return SEVERITY_ORDER
    .map((severity) => ({
      id: severity,
      label: severityLabels.value[severity],
      value: counts.get(severity) ?? 0,
      color: SEVERITY_COLOR[severity],
    }))
    .filter((segment) => segment.value > 0)
})

function buildStackedFindingBars(
  items: readonly FindingView[],
  keyOf: (finding: FindingView) => string,
  limit?: number,
): HorizontalBarItem[] {
  const grouped = new Map<string, Map<Severity, number>>()
  for (const finding of items) {
    const key = keyOf(finding)
    let bySeverity = grouped.get(key)
    if (!bySeverity) {
      bySeverity = new Map<Severity, number>()
      grouped.set(key, bySeverity)
    }
    bySeverity.set(finding.severity, (bySeverity.get(finding.severity) ?? 0) + 1)
  }
  const bars: HorizontalBarItem[] = Array.from(grouped.entries()).map(([key, bySeverity]) => {
    let total = 0
    const segments = SEVERITY_ORDER
      .map((severity) => {
        const count = bySeverity.get(severity) ?? 0
        total += count
        return {
          id: severity,
          label: severityLabels.value[severity],
          value: count,
          color: SEVERITY_COLOR[severity],
        }
      })
      .filter((segment) => segment.value > 0)
    return { id: key, label: key, value: total, segments }
  })
  bars.sort((a, b) => b.value - a.value || a.label.localeCompare(b.label))
  return limit ? bars.slice(0, limit) : bars
}

const findingScannerBars = computed(() =>
  buildStackedFindingBars(findingsResource.data.value, (f) => f.scanner),
)

const topComponentBars = computed(() =>
  buildStackedFindingBars(findingsResource.data.value, (f) => f.component, 5),
)

function focusFindingsTab(sort: FindingSort): void {
  activeTab.value = 'vulnerabilities'
  findingSortBy.value = sort
  findingSortDir.value = sort === 'severity' || sort === 'created' ? 'desc' : 'asc'
  findingsPagination.page.value = 1
  syncFindingRouteAndFetch()
}
const completedScans = computed(
  () => scans.history.filter((job) => job.status === 'COMPLETED').length,
)
const failedScans = computed(
  () => scans.history.filter((job) => job.status === 'FAILED').length,
)
const openFindings = computed(() =>
  findingsResource.data.value.filter((item) => item.status === 'OPEN'),
)
const criticalHighCount = computed(
  () =>
    openFindings.value.filter(
      (item) => item.severity === 'CRITICAL' || item.severity === 'HIGH',
    ).length,
)
const hasFinishedScans = computed(() =>
  scans.history.some((job) => job.status === 'COMPLETED' || job.status === 'FAILED'),
)

const {
  finished: logFinished,
  error: logError,
  segments: logSegments,
  reset: resetLogs,
  start: startLogs,
} = useScanLogs({
  scanId: selectedScanId,
  onFinished: () => {
    if (imageId.value) {
      void scans.loadHistory(imageId.value)
      void findingsResource.execute(imageId.value)
    }
  },
  errorFallback: () => t('common.errorPrefix'),
})

onMounted(() => {
  if (!images.items.length) {
    void images.load()
  }
})

watch(
  imageId,
  (id) => {
    closeScanDetail()
    if (id) {
      if (hasInitialScanQuery) {
        void scans.loadHistory(id, buildScanParams())
      } else {
        void scans.loadHistory(id)
      }
      if (hasInitialFindingQuery) {
        void findingsResource.execute(id, buildFindingParams())
      } else {
        void findingsResource.execute(id)
      }
    }
  },
  { immediate: true },
)

watch(scanSheetOpen, (isOpen, wasOpen) => {
  if (wasOpen && !isOpen && imageId.value) {
    void scans.loadHistory(imageId.value)
  }
})

function selectScan(job: JobView): void {
  resetLogs()
  selectedScanId.value = job.id
  void startLogs()
}

function closeScanDetail(): void {
  resetLogs()
  selectedScanId.value = null
}

async function downloadReport(type: ReportType): Promise<void> {
  const scan = selectedScan.value
  if (!scan || downloadingReport.value) return
  downloadingReport.value = type
  try {
    await downloadScanReport(scan.id, type, locale.value)
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('reports.downloadFailed'))
  } finally {
    downloadingReport.value = null
  }
}

async function clearHistory(): Promise<void> {
  if (!imageId.value || clearingHistory.value) return
  clearingHistory.value = true
  try {
    closeScanDetail()
    await scans.clearHistory(imageId.value)
    await findingsResource.execute(imageId.value)
    toast.success(t('images.historyCleared'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('common.errorPrefix'))
  } finally {
    clearingHistory.value = false
  }
}

function duration(job: { startedAt: string | null; createdAt: string; finishedAt: string | null }): string {
  return (
    formatCompactDuration(
      job.startedAt ?? job.createdAt,
      job.finishedAt,
      t('common.durationLessThanSecond'),
    ) ?? t('common.noValue')
  )
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <div class="flex flex-wrap items-center justify-between gap-4">
      <div class="flex flex-col gap-2">
        <RouterLink
          to="/images"
          class="inline-flex w-fit items-center gap-1.5 text-xs font-medium text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft class="size-3.5" aria-hidden="true" />
          {{ t('nav.images') }}
        </RouterLink>
        <div class="flex flex-wrap items-center gap-2.5">
          <Container class="size-5 text-muted-foreground" aria-hidden="true" />
          <h1 class="font-mono text-xl font-semibold tracking-tight text-foreground">
            {{ image?.reference ?? `#${imageId}` }}
          </h1>
          <Badge v-if="image" variant="outline" class="font-mono">{{ image.architecture }}</Badge>
          <Badge v-if="image" variant="secondary">
            {{ image.sourceType === 'ARCHIVE' ? t('images.sourceArchive') : t('images.sourceRegistry') }}
          </Badge>
        </div>
        <p class="text-sm text-muted-foreground">{{ t('images.detailDescription') }}</p>
      </div>

      <Button v-if="image" type="button" @click="scanSheetOpen = true">
        <Play data-icon="inline-start" aria-hidden="true" />
        {{ t('images.scanNow') }}
      </Button>
    </div>

    <div class="grid grid-cols-2 gap-4 lg:grid-cols-4">
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('images.statsTotalScans') }}</p>
          <Skeleton v-if="scans.historyLoading && !scans.history.length" class="mt-1 h-8 w-16" />
          <p v-else class="mt-1 font-mono text-2xl font-semibold tabular-nums">{{ totalScans }}</p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('images.statsCompletedScans') }}</p>
          <Skeleton v-if="scans.historyLoading && !scans.history.length" class="mt-1 h-8 w-16" />
          <p v-else class="mt-1 font-mono text-2xl font-semibold tabular-nums">
            {{ completedScans }}
            <span v-if="failedScans > 0" class="text-xs font-normal text-severity-critical">
              ({{ failedScans }} {{ t('scans.summaryFailing').toLowerCase() }})
            </span>
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('images.statsOpenVulns') }}</p>
          <Skeleton
            v-if="findingsResource.pending.value && !findingsResource.data.value.length"
            class="mt-1 h-8 w-16"
          />
          <p v-else class="mt-1 font-mono text-2xl font-semibold tabular-nums">
            {{ openFindings.length }}
          </p>
        </CardContent>
      </Card>
      <Card>
        <CardContent class="pt-5">
          <p class="text-xs text-muted-foreground">{{ t('images.statsCriticalHigh') }}</p>
          <Skeleton
            v-if="findingsResource.pending.value && !findingsResource.data.value.length"
            class="mt-1 h-8 w-16"
          />
          <p
            v-else
            class="mt-1 font-mono text-2xl font-semibold tabular-nums"
            :class="criticalHighCount > 0 ? 'text-severity-critical' : 'text-foreground'"
          >
            {{ criticalHighCount }}
          </p>
        </CardContent>
      </Card>
    </div>

    <section
      v-if="findingsResource.data.value.length"
      class="grid gap-4 lg:grid-cols-3"
    >
      <Card>
        <CardHeader>
          <CardTitle class="text-sm font-medium">{{ t('images.chartBySeverity') }}</CardTitle>
        </CardHeader>
        <CardContent>
          <DonutChart
            :segments="findingSeveritySegments"
            :center-value="n(findingsResource.data.value.length, 'integer')"
            :center-label="t('dashboard.totalFindings')"
            :aria-label="t('images.chartBySeverity')"
            @select="focusFindingsTab('severity')"
          />
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle class="text-sm font-medium">{{ t('images.chartByScanner') }}</CardTitle>
        </CardHeader>
        <CardContent>
          <HorizontalBarChart
            :items="findingScannerBars"
            :aria-label="t('images.chartByScanner')"
            @select="focusFindingsTab('scanner')"
          />
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle class="text-sm font-medium">{{ t('images.chartTopComponents') }}</CardTitle>
        </CardHeader>
        <CardContent>
          <HorizontalBarChart
            :items="topComponentBars"
            :aria-label="t('images.chartTopComponents')"
            @select="focusFindingsTab('component')"
          />
        </CardContent>
      </Card>
    </section>

    <Tabs v-model="activeTab" class="w-full">
      <div class="mb-4 flex flex-wrap items-center justify-between gap-2">
        <TabsList>
          <TabsTrigger value="scans">
            <History class="size-3.5" aria-hidden="true" />
            {{ t('images.tabScans') }} ({{ totalScans }})
          </TabsTrigger>
          <TabsTrigger value="vulnerabilities">
            <ShieldAlert class="size-3.5" aria-hidden="true" />
            {{ t('images.tabVulnerabilities') }} ({{ findingsResource.data.value.length }})
          </TabsTrigger>
        </TabsList>

        <Button
          v-if="activeTab === 'scans' && hasFinishedScans"
          type="button"
          variant="ghost"
          size="sm"
          class="text-destructive hover:text-destructive"
          :disabled="clearingHistory || scans.historyLoading"
          @click="clearHistory"
        >
          <Trash2 data-icon="inline-start" aria-hidden="true" />
          {{ t('images.clearHistory') }}
        </Button>
      </div>

      <TabsContent value="scans" class="flex flex-col gap-4">
        <Alert v-if="scans.historyError" variant="destructive">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ scans.historyError }}</AlertDescription>
        </Alert>

        <TableSkeleton v-if="scans.historyLoading && !scans.history.length" :rows="5" :columns="6" />

        <div v-else-if="scans.history.length" class="border border-border bg-card">
          <Table>
            <TableHeader>
              <TableRow class="hover:bg-transparent">
                <SortableTableHead
                  :label="'#'"
                  :active="scanSortBy === 'id'"
                  :direction="scanSortDir"
                  class="w-0"
                  @sort="toggleScanSort('id')"
                />
                <SortableTableHead
                  :label="t('scans.lastScan')"
                  :active="scanSortBy === 'status'"
                  :direction="scanSortDir"
                  @sort="toggleScanSort('status')"
                />
                <SortableTableHead
                  :label="t('schedules.scanners')"
                  :active="scanSortBy === 'scanners'"
                  :direction="scanSortDir"
                  @sort="toggleScanSort('scanners')"
                />
                <SortableTableHead
                  :label="t('scans.started')"
                  :active="scanSortBy === 'started'"
                  :direction="scanSortDir"
                  @sort="toggleScanSort('started')"
                />
                <SortableTableHead
                  :label="t('scans.duration')"
                  :active="scanSortBy === 'duration'"
                  :direction="scanSortDir"
                  class="text-right"
                  @sort="toggleScanSort('duration')"
                />
                <SortableTableHead
                  :label="t('schedules.runTrigger')"
                  :active="scanSortBy === 'trigger'"
                  :direction="scanSortDir"
                  @sort="toggleScanSort('trigger')"
                />
                <SortableTableHead
                  :label="t('scans.failureReason')"
                  :active="scanSortBy === 'failureReason'"
                  :direction="scanSortDir"
                  @sort="toggleScanSort('failureReason')"
                />
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow
                v-for="job in scansPagination.paginatedItems.value"
                :key="job.id"
                class="cursor-pointer"
                :class="selectedScanId === job.id ? 'bg-muted/60' : ''"
                @click="selectScan(job)"
              >
                <TableCell class="font-mono text-xs tabular-nums text-muted-foreground">
                  {{ job.id }}
                </TableCell>
                <TableCell>
                  <JobStatusBadge :status="job.status" />
                </TableCell>
                <TableCell>
                  <div class="flex flex-wrap gap-1">
                    <Badge v-for="scanner in job.scanners" :key="scanner" variant="secondary">
                      {{ scanner }}
                    </Badge>
                  </div>
                </TableCell>
                <TableCell class="text-xs">
                  <TimestampCell :value="job.startedAt ?? job.createdAt" mode="relative" />
                </TableCell>
                <TableCell class="text-right font-mono text-xs tabular-nums text-muted-foreground">
                  {{ duration(job) }}
                </TableCell>
                <TableCell>
                  <span class="label-micro">{{ job.triggeredBy }}</span>
                </TableCell>
                <TableCell class="max-w-md truncate text-xs text-muted-foreground">
                  {{ job.errorMessage || t('common.noValue') }}
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>

        <TablePagination
          v-if="scans.history.length"
          :page="scansPagination.page.value"
          v-model:page-size="scansPagination.pageSize.value"
          :total-items="scansPagination.totalItems.value"
          :total-pages="scansPagination.totalPages.value"
          @update:page="onScanPageChange"
        />

        <Empty v-else class="border border-dashed border-border bg-card py-12">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <History aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('scans.historyEmpty') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>

        <Card v-if="selectedScan" class="animate-in fade-in-0 slide-in-from-top-2 duration-200">
          <CardHeader class="flex flex-row items-center justify-between gap-2 pb-3">
            <div class="flex flex-wrap items-center gap-2">
              <CardTitle class="font-mono text-sm">
                {{ t('images.logsTitle', { id: selectedScan.id }) }}
              </CardTitle>
              <JobStatusBadge :status="selectedScan.status" />
              <Badge v-if="!logFinished" variant="secondary" class="text-[10px]">
                {{ t('images.logsLive') }}
              </Badge>
            </div>
            <div class="flex items-center gap-1">
              <DropdownMenu>
                <DropdownMenuTrigger as-child>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    :disabled="downloadingReport !== null"
                  >
                    <Download data-icon="inline-start" aria-hidden="true" />
                    {{ t('reports.download') }}
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  <DropdownMenuItem
                    v-for="type in REPORT_TYPES"
                    :key="type"
                    :disabled="downloadingReport !== null"
                    @select="downloadReport(type)"
                  >
                    {{ t(REPORT_TYPE_LABELS[type]) }}
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
              <Button
                type="button"
                variant="ghost"
                size="icon-xs"
                :aria-label="t('common.close')"
                @click="closeScanDetail"
              >
                <X aria-hidden="true" />
              </Button>
            </div>
          </CardHeader>
          <CardContent class="flex flex-col gap-4">
            <Alert
              v-if="selectedScan.status === 'FAILED' && selectedScan.errorMessage"
              variant="destructive"
            >
              <ShieldX aria-hidden="true" />
              <AlertTitle>{{ t('scans.scanFailedTitle') }}</AlertTitle>
              <AlertDescription>
                <ScanDiagnostics :message="selectedScan.errorMessage" />
              </AlertDescription>
            </Alert>
            <div
              v-else-if="selectedScan.errorMessage"
              class="flex flex-col gap-1 text-muted-foreground"
            >
              <span class="label-micro">{{ t('scans.warnings') }}</span>
              <ScanDiagnostics :message="selectedScan.errorMessage" />
            </div>

            <div class="flex flex-col border border-border bg-background">
              <div class="flex items-center gap-2 border-b border-border px-3 py-1.5 text-xs text-muted-foreground">
                <Terminal class="size-3.5" aria-hidden="true" />
                <span>{{ t('images.viewLogs') }}</span>
              </div>
              <Alert v-if="logError" variant="destructive" class="m-3">
                <AlertCircle aria-hidden="true" />
                <AlertDescription>{{ logError }}</AlertDescription>
              </Alert>
              <pre
                ref="logPre"
                class="max-h-72 overflow-y-auto p-3 font-mono text-xs leading-relaxed text-foreground whitespace-pre-wrap"
              ><template v-if="logSegments.length"><span
                  v-for="(seg, idx) in logSegments"
                  :key="idx"
                  :class="seg.className"
                >{{ seg.text }}</span></template><template v-else>{{ logFinished ? t('images.logsUnavailable') : t('images.logsEmpty') }}</template></pre>
            </div>

            <div v-if="selectedScanFindings.length" class="flex flex-col gap-2">
              <h3 class="text-xs font-semibold uppercase tracking-wider text-muted-foreground">
                {{ t('images.tabVulnerabilities') }} ({{ selectedScanFindings.length }})
              </h3>
              <div class="border border-border">
                <Table>
                  <TableHeader>
                    <TableRow class="hover:bg-transparent">
                      <SortableTableHead
                        :label="t('findings.vulnerability')"
                        :active="findingSortBy === 'vulnerability'"
                        :direction="findingSortDir"
                        @sort="toggleFindingSort('vulnerability')"
                      />
                      <SortableTableHead
                        :label="t('findings.severity')"
                        :active="findingSortBy === 'severity'"
                        :direction="findingSortDir"
                        @sort="toggleFindingSort('severity')"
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
                        :label="t('findings.status')"
                        :active="findingSortBy === 'status'"
                        :direction="findingSortDir"
                        @sort="toggleFindingSort('status')"
                      />
                      <TableHead v-if="settings.findingExplanationAvailable" class="text-right">
                        {{ t('common.actions') }}
                      </TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    <TableRow
                      v-for="finding in selectedScanFindings"
                      :key="finding.id"
                      class="cursor-pointer"
                      @click="openFindingDetails(finding)"
                    >
                      <TableCell>
                        <button
                          type="button"
                          class="font-mono text-xs font-medium text-foreground underline-offset-4 hover:text-primary hover:underline"
                          @click.stop="openFindingDetails(finding)"
                        >
                          {{ finding.vulnId }}
                        </button>
                      </TableCell>
                      <TableCell><SeverityBadge :severity="finding.severity" /></TableCell>
                      <TableCell class="font-mono text-xs">
                        {{ finding.component }}
                        <span v-if="finding.version" class="text-muted-foreground">
                          @ {{ finding.version }}
                        </span>
                      </TableCell>
                      <TableCell><Badge variant="secondary">{{ finding.scanner }}</Badge></TableCell>
                      <TableCell>
                        <Badge variant="outline">{{ findingStatusLabels[finding.status] }}</Badge>
                      </TableCell>
                      <TableCell v-if="settings.findingExplanationAvailable" class="text-right" @click.stop>
                        <Button
                          type="button"
                          variant="ghost"
                          size="sm"
                          :aria-label="`${t('findings.explain')} ${finding.vulnId}`"
                          @click="explainFinding(finding)"
                        >
                          <Sparkles data-icon="inline-start" aria-hidden="true" />
                          {{ t('findings.explain') }}
                        </Button>
                      </TableCell>
                    </TableRow>
                  </TableBody>
                </Table>
              </div>
            </div>
          </CardContent>
        </Card>
      </TabsContent>

      <TabsContent value="vulnerabilities">
        <Alert v-if="findingsResource.error.value" variant="destructive" class="mb-4">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ findingsResource.error.value }}</AlertDescription>
        </Alert>

        <TableSkeleton v-if="findingsResource.pending.value" :rows="5" :columns="5" />

        <div v-else-if="findingsResource.data.value.length" class="border border-border bg-card">
          <Table>
            <TableHeader>
              <TableRow class="hover:bg-transparent">
                <SortableTableHead
                  :label="t('findings.vulnerability')"
                  :active="findingSortBy === 'vulnerability'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('vulnerability')"
                />
                <SortableTableHead
                  :label="t('findings.severity')"
                  :active="findingSortBy === 'severity'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('severity')"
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
                  :label="t('findings.status')"
                  :active="findingSortBy === 'status'"
                  :direction="findingSortDir"
                  @sort="toggleFindingSort('status')"
                />
                <TableHead v-if="settings.findingExplanationAvailable" class="text-right">
                  {{ t('common.actions') }}
                </TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow
                v-for="finding in findingsPagination.paginatedItems.value"
                :key="finding.id"
                class="cursor-pointer"
                @click="openFindingDetails(finding)"
              >
                <TableCell>
                  <button
                    type="button"
                    class="font-mono text-xs font-medium text-foreground underline-offset-4 hover:text-primary hover:underline"
                    @click.stop="openFindingDetails(finding)"
                  >
                    {{ finding.vulnId }}
                  </button>
                </TableCell>
                <TableCell>
                  <SeverityBadge :severity="finding.severity" />
                </TableCell>
                <TableCell class="font-mono text-xs text-foreground">
                  {{ finding.component }}
                  <span v-if="finding.version" class="text-muted-foreground">
                    @ {{ finding.version }}
                  </span>
                </TableCell>
                <TableCell>
                  <Badge variant="secondary">{{ finding.scanner }}</Badge>
                </TableCell>
                <TableCell>
                  <Badge variant="outline">
                    {{ findingStatusLabels[finding.status] }}
                  </Badge>
                </TableCell>
                <TableCell v-if="settings.findingExplanationAvailable" class="text-right" @click.stop>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    :aria-label="`${t('findings.explain')} ${finding.vulnId}`"
                    @click="explainFinding(finding)"
                  >
                    <Sparkles data-icon="inline-start" aria-hidden="true" />
                    {{ t('findings.explain') }}
                  </Button>
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>

        <TablePagination
          v-if="findingsResource.data.value.length"
          :page="findingsPagination.page.value"
          v-model:page-size="findingsPagination.pageSize.value"
          :total-items="findingsPagination.totalItems.value"
          :total-pages="findingsPagination.totalPages.value"
          @update:page="onFindingPageChange"
        />

        <Empty v-else class="border border-dashed border-border bg-card py-12">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <ShieldAlert aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('images.vulnerabilitiesEmpty') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>
      </TabsContent>
    </Tabs>

    <TriggerScanSheet v-model:open="scanSheetOpen" :image="image" />
    <FindingDetailSheet
      v-model:open="findingDetailOpen"
      :finding="selectedFinding"
      @status-change="changeFindingStatus"
    />
  </div>
</template>

<script setup lang="ts">
import {
  Activity,
  AlertCircle,
  Container,
  OctagonAlert,
  RefreshCw,
  ShieldAlert,
} from '@lucide/vue'
import { computed, onMounted, shallowRef } from 'vue'
import { RouterLink } from 'vue-router'
import type { JobStatus, Severity } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import DonutChart, { type DonutSegment } from '@/components/charts/DonutChart.vue'
import HorizontalBarChart, { type HorizontalBarItem } from '@/components/charts/HorizontalBarChart.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
import SortableTableHead from '@/components/shared/SortableTableHead.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card'
import {
  Empty,
  EmptyDescription,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import {
  Table,
  TableBody,
  TableCell,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n, type AppLocale } from '@/i18n'
import { useDomainLabels } from '@/i18n/domain'
import { formatScanDuration } from '@/lib/date'
import { sortJobs, type JobSort, type SortDirection } from '@/lib/imageSort'
import { useDashboardStore } from '@/stores/dashboard'

const CANONICAL_SEVERITIES: readonly Severity[] = [
  'CRITICAL',
  'HIGH',
  'MEDIUM',
  'LOW',
  'INFO',
  'UNKNOWN',
]

const SEVERITY_BAR_CLASS: Record<Severity, string> = {
  CRITICAL: 'bg-severity-critical',
  HIGH: 'bg-severity-high',
  MEDIUM: 'bg-severity-medium',
  LOW: 'bg-severity-low',
  INFO: 'bg-severity-info',
  UNKNOWN: 'bg-severity-unknown',
}

const SEVERITY_COLOR: Record<Severity, string> = {
  CRITICAL: 'var(--severity-critical)',
  HIGH: 'var(--severity-high)',
  MEDIUM: 'var(--severity-medium)',
  LOW: 'var(--severity-low)',
  INFO: 'var(--severity-info)',
  UNKNOWN: 'var(--severity-unknown)',
}

const JOB_STATUS_ORDER: readonly JobStatus[] = ['COMPLETED', 'FAILED', 'RUNNING', 'QUEUED']

const JOB_STATUS_COLOR: Record<JobStatus, string> = {
  COMPLETED: 'var(--status-success)',
  FAILED: 'var(--severity-critical)',
  RUNNING: 'var(--status-running)',
  QUEUED: 'var(--status-warning)',
}

const dashboard = useDashboardStore()
const { t, n, locale } = useTidecheckI18n()
const { severityLabels, jobStatusLabels } = useDomainLabels()

const currentLocale = computed(() => (locale.value === 'es' ? 'es' : 'en') as AppLocale)

onMounted(() => {
  void dashboard.load()
})

const metrics = computed(() => {
  const summary = dashboard.summary
  return [
    {
      id: 'images',
      label: t('dashboard.imagesTracked'),
      value: summary?.activeImages ?? 0,
      hint: t('dashboard.activeImagesHint'),
      to: '/images',
      icon: Container,
      emphasis: false,
    },
    {
      id: 'findings',
      label: t('dashboard.openFindings'),
      value: summary?.openFindings ?? 0,
      hint: t('dashboard.openFindingsHint'),
      to: '/vulnerabilities?status=OPEN',
      icon: ShieldAlert,
      emphasis: false,
    },
    {
      id: 'critical',
      label: t('dashboard.criticalFindings'),
      value: summary?.criticalOpenFindings ?? 0,
      hint: t('dashboard.criticalFindingsHint'),
      to: '/vulnerabilities?severity=CRITICAL&status=OPEN',
      icon: OctagonAlert,
      emphasis: (summary?.criticalOpenFindings ?? 0) > 0,
    },
    {
      id: 'scans',
      label: t('dashboard.scans24h'),
      value: summary?.scansLast24Hours ?? 0,
      hint: t('dashboard.scans24hHint'),
      to: '/scheduled-scans',
      icon: Activity,
      emphasis: false,
    },
  ]
})

const severityRows = computed(() => {
  const counts = dashboard.summary?.findingsBySeverity ?? {}
  const entries = CANONICAL_SEVERITIES
    .map((severity) => ({ severity, count: counts[severity] ?? 0 }))
    .filter((entry) => entry.count > 0)
  const max = Math.max(1, ...entries.map((entry) => entry.count))
  return entries.map((entry) => ({
    ...entry,
    percent: Math.round((entry.count / max) * 100),
    barClass: SEVERITY_BAR_CLASS[entry.severity],
  }))
})

const totalSeverityFindings = computed(() =>
  severityRows.value.reduce((sum, row) => sum + row.count, 0),
)

const severityDonutSegments = computed<DonutSegment[]>(() =>
  severityRows.value.map((row) => ({
    id: row.severity,
    label: severityLabels.value[row.severity],
    value: row.count,
    color: SEVERITY_COLOR[row.severity],
    to: `/vulnerabilities?severity=${row.severity}&status=OPEN`,
  })),
)

const scanStatusSegments = computed<DonutSegment[]>(() => {
  const jobs = dashboard.summary?.recentJobs ?? []
  if (!jobs.length) return []
  const counts = new Map<JobStatus, number>()
  for (const job of jobs) {
    counts.set(job.status, (counts.get(job.status) ?? 0) + 1)
  }
  return JOB_STATUS_ORDER
    .map((status) => ({
      id: status,
      label: jobStatusLabels.value[status],
      value: counts.get(status) ?? 0,
      color: JOB_STATUS_COLOR[status],
      to: '/vulnerabilities?tab=images',
    }))
    .filter((segment) => segment.value > 0)
})

const scanSuccessRate = computed(() => {
  const jobs = dashboard.summary?.recentJobs ?? []
  let completed = 0
  let finished = 0
  for (const job of jobs) {
    if (job.status === 'COMPLETED') {
      completed++
      finished++
    } else if (job.status === 'FAILED') {
      finished++
    }
  }
  return finished > 0 ? `${Math.round((completed / finished) * 100)}%` : '0%'
})

const scannerActivityItems = computed<HorizontalBarItem[]>(() => {
  const jobs = dashboard.summary?.recentJobs ?? []
  if (!jobs.length) return []
  const byScanner = new Map<string, Record<JobStatus, number>>()
  for (const job of jobs) {
    for (const scanner of job.scanners) {
      const entry = byScanner.get(scanner) ?? {
        COMPLETED: 0,
        FAILED: 0,
        RUNNING: 0,
        QUEUED: 0,
      }
      entry[job.status]++
      byScanner.set(scanner, entry)
    }
  }
  return Array.from(byScanner.entries())
    .map(([scanner, counts]) => {
      const total = JOB_STATUS_ORDER.reduce((sum, status) => sum + counts[status], 0)
      return {
        id: scanner,
        label: scanner,
        value: total,
        to: '/vulnerabilities?tab=images',
        segments: JOB_STATUS_ORDER
          .filter((status) => counts[status] > 0)
          .map((status) => ({
            id: status,
            label: jobStatusLabels.value[status],
            value: counts[status],
            color: JOB_STATUS_COLOR[status],
          })),
      }
    })
    .sort((a, b) => b.value - a.value || a.label.localeCompare(b.label))
})

const jobSortBy = shallowRef<JobSort>('started')
const jobSortDir = shallowRef<SortDirection>('desc')

const sortedRecentJobs = computed(() =>
  sortJobs(dashboard.summary?.recentJobs ?? [], jobSortBy.value, jobSortDir.value),
)

function toggleJobSort(column: JobSort): void {
  if (jobSortBy.value === column) {
    jobSortDir.value = jobSortDir.value === 'asc' ? 'desc' : 'asc'
  } else {
    jobSortBy.value = column
    jobSortDir.value = column === 'started' || column === 'duration' || column === 'id' ? 'desc' : 'asc'
  }
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader :title="t('dashboard.title')" :description="t('dashboard.description')">
      <template #actions>
        <Button
          type="button"
          variant="outline"
          size="sm"
          :disabled="dashboard.loading"
          @click="dashboard.refresh()"
        >
          <RefreshCw
            data-icon="inline-start"
            :class="dashboard.loading ? 'motion-safe:animate-spin' : undefined"
            aria-hidden="true"
          />
          {{ t('common.refresh') }}
        </Button>
      </template>
    </PageHeader>

    <Alert v-if="dashboard.error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ dashboard.error }}</AlertDescription>
    </Alert>

    <section class="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
      <RouterLink
        v-for="metric in metrics"
        :key="metric.id"
        :to="metric.to"
        class="group rounded-xl focus-visible:outline-none"
      >
        <Card class="h-full transition-colors group-hover:border-primary/50">
          <CardHeader class="flex flex-row items-center justify-between pb-2">
            <CardTitle class="text-sm font-medium text-muted-foreground">
              {{ metric.label }}
            </CardTitle>
            <component
              :is="metric.icon"
              :class="[
                'size-4',
                metric.emphasis ? 'text-severity-critical' : 'text-muted-foreground',
              ]"
              aria-hidden="true"
            />
          </CardHeader>
          <CardContent class="flex flex-col gap-1">
            <p
              :class="[
                'text-3xl font-semibold tracking-tight tabular-nums',
                metric.emphasis ? 'text-severity-critical' : 'text-foreground',
              ]"
            >
              {{ n(metric.value, 'integer') }}
            </p>
            <p class="text-xs text-muted-foreground">{{ metric.hint }}</p>
          </CardContent>
        </Card>
      </RouterLink>
    </section>

    <div class="grid gap-6 lg:grid-cols-12">
      <Card class="lg:col-span-4">
        <CardHeader class="flex flex-row items-center justify-between">
          <CardTitle class="text-base">{{ t('dashboard.findingsBySeverity') }}</CardTitle>
          <Button as-child variant="ghost" size="sm">
            <RouterLink to="/vulnerabilities">{{ t('dashboard.viewAll') }}</RouterLink>
          </Button>
        </CardHeader>
        <CardContent>
          <TableSkeleton v-if="dashboard.loading && !dashboard.summary" :rows="4" :columns="2" />
          <div v-else-if="severityRows.length" class="flex flex-col gap-5">
            <DonutChart
              :segments="severityDonutSegments"
              :center-value="n(totalSeverityFindings, 'integer')"
              :center-label="t('dashboard.totalFindings')"
              :aria-label="t('dashboard.findingsBySeverity')"
            />
            <ul class="flex flex-col gap-3">
              <li v-for="row in severityRows" :key="row.severity">
                <RouterLink
                  :to="`/vulnerabilities?severity=${row.severity}&status=OPEN`"
                  :aria-label="t('dashboard.filterBySeverity', { severity: row.severity })"
                  class="flex flex-col gap-1.5 rounded-md p-1.5 transition-colors hover:bg-muted/60"
                >
                  <div class="flex items-center justify-between gap-2">
                    <SeverityBadge :severity="row.severity" />
                    <span class="text-sm font-semibold text-foreground tabular-nums">
                      {{ n(row.count, 'integer') }}
                    </span>
                  </div>
                  <div class="h-1.5 w-full overflow-hidden rounded-full bg-muted">
                    <div
                      :class="['h-full rounded-full transition-all', row.barClass]"
                      :style="{ width: `${row.percent}%` }"
                    />
                  </div>
                </RouterLink>
              </li>
            </ul>
          </div>
          <Empty v-else class="border border-dashed border-border py-8">
            <EmptyHeader>
              <EmptyMedia variant="icon">
                <ShieldAlert aria-hidden="true" />
              </EmptyMedia>
              <EmptyTitle>{{ t('dashboard.noFindings') }}</EmptyTitle>
            </EmptyHeader>
          </Empty>
        </CardContent>
      </Card>

      <Card class="lg:col-span-8">
        <CardHeader class="flex flex-row items-center justify-between">
          <CardTitle id="recent-scans-heading" class="text-base">
            {{ t('dashboard.recentScans') }}
          </CardTitle>
          <Button as-child variant="ghost" size="sm">
            <RouterLink to="/scheduled-scans">{{ t('dashboard.viewAll') }}</RouterLink>
          </Button>
        </CardHeader>
        <CardContent>
          <TableSkeleton v-if="dashboard.loading && !dashboard.summary" :rows="4" :columns="4" />
          <DataTableContainer
            v-else-if="dashboard.summary?.recentJobs.length"
            label-id="recent-scans-heading"
          >
            <Table>
              <TableHeader>
                <TableRow>
                  <SortableTableHead
                    :label="t('dashboard.image')"
                    :active="jobSortBy === 'image'"
                    :direction="jobSortDir"
                    @sort="toggleJobSort('image')"
                  />
                  <SortableTableHead
                    :label="t('dashboard.scanners')"
                    :active="jobSortBy === 'scanners'"
                    :direction="jobSortDir"
                    @sort="toggleJobSort('scanners')"
                  />
                  <SortableTableHead
                    :label="t('dashboard.status')"
                    :active="jobSortBy === 'status'"
                    :direction="jobSortDir"
                    @sort="toggleJobSort('status')"
                  />
                  <SortableTableHead
                    :label="t('dashboard.started')"
                    :active="jobSortBy === 'started'"
                    :direction="jobSortDir"
                    @sort="toggleJobSort('started')"
                  />
                  <SortableTableHead
                    :label="t('dashboard.duration')"
                    :active="jobSortBy === 'duration'"
                    :direction="jobSortDir"
                    @sort="toggleJobSort('duration')"
                  />
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="job in sortedRecentJobs" :key="job.id">
                  <TableCell
                    class="max-w-56 truncate font-mono text-xs font-medium text-foreground"
                    :title="job.imageReference ?? `#${job.imageId}`"
                  >
                    {{ job.imageReference ?? `#${job.imageId}` }}
                  </TableCell>
                  <TableCell>
                    <div class="flex flex-wrap gap-1">
                      <Badge
                        v-for="scanner in job.scanners"
                        :key="scanner"
                        variant="secondary"
                        class="font-mono text-xs"
                      >
                        {{ scanner }}
                      </Badge>
                    </div>
                  </TableCell>
                  <TableCell>
                    <JobStatusBadge :status="job.status" />
                  </TableCell>
                  <TableCell>
                    <TimestampCell :value="job.startedAt ?? job.createdAt" mode="relative" />
                  </TableCell>
                  <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
                    {{
                      formatScanDuration(
                        job.startedAt,
                        job.finishedAt,
                        currentLocale,
                        t('common.durationLessThanSecond'),
                      ) ?? t('common.noValue')
                    }}
                  </TableCell>
                </TableRow>
              </TableBody>
            </Table>
          </DataTableContainer>
          <Empty v-else class="border border-dashed border-border py-8">
            <EmptyHeader>
              <EmptyMedia variant="icon">
                <Activity aria-hidden="true" />
              </EmptyMedia>
              <EmptyTitle>{{ t('dashboard.noScans') }}</EmptyTitle>
              <EmptyDescription>{{ t('images.registerSubtitle') }}</EmptyDescription>
            </EmptyHeader>
          </Empty>
        </CardContent>
      </Card>
    </div>

    <section v-if="dashboard.summary?.recentJobs.length" class="grid gap-6 lg:grid-cols-2">
      <Card>
        <CardHeader class="flex flex-row items-center justify-between">
          <CardTitle class="text-base">{{ t('dashboard.scanStatusBreakdown') }}</CardTitle>
          <span class="font-mono text-xs text-muted-foreground tabular-nums">
            {{ n(dashboard.summary.recentJobs.length, 'integer') }} {{ t('dashboard.recentJobsCount') }}
          </span>
        </CardHeader>
        <CardContent>
          <DonutChart
            :segments="scanStatusSegments"
            :center-value="scanSuccessRate"
            :center-label="t('dashboard.successRate')"
            :aria-label="t('dashboard.scanStatusBreakdown')"
          />
        </CardContent>
      </Card>

      <Card>
        <CardHeader class="flex flex-row items-center justify-between">
          <CardTitle class="text-base">{{ t('dashboard.scannerActivity') }}</CardTitle>
          <Button as-child variant="ghost" size="sm">
            <RouterLink to="/vulnerabilities?tab=images">{{ t('dashboard.viewAll') }}</RouterLink>
          </Button>
        </CardHeader>
        <CardContent>
          <HorizontalBarChart
            :items="scannerActivityItems"
            :aria-label="t('dashboard.scannerActivity')"
          />
        </CardContent>
      </Card>
    </section>
  </div>
</template>

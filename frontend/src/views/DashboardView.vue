<script setup lang="ts">
import {
  Activity,
  AlertCircle,
  Container,
  OctagonAlert,
  RefreshCw,
  ShieldAlert,
} from '@lucide/vue'
import { computed, onMounted } from 'vue'
import { RouterLink } from 'vue-router'
import type { Severity } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import SeverityBadge from '@/components/shared/SeverityBadge.vue'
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
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n, type AppLocale } from '@/i18n'
import { formatScanDuration } from '@/lib/date'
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

const dashboard = useDashboardStore()
const { t, n, locale } = useTidecheckI18n()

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
          <ul v-else-if="severityRows.length" class="flex flex-col gap-3">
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
                  <TableHead>{{ t('dashboard.image') }}</TableHead>
                  <TableHead>{{ t('dashboard.scanners') }}</TableHead>
                  <TableHead>{{ t('dashboard.status') }}</TableHead>
                  <TableHead>{{ t('dashboard.started') }}</TableHead>
                  <TableHead>{{ t('dashboard.duration') }}</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                <TableRow v-for="job in dashboard.summary.recentJobs" :key="job.id">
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
  </div>
</template>

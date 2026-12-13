<script setup lang="ts">
import { AlertCircle, History, ShieldX } from '@lucide/vue'
import { computed, shallowRef, watch } from 'vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import ScanDiagnostics from '@/components/shared/ScanDiagnostics.vue'
import SortableTableHead from '@/components/shared/SortableTableHead.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Empty, EmptyHeader, EmptyMedia, EmptyTitle } from '@/components/ui/empty'
import { ScrollArea } from '@/components/ui/scroll-area'
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetHeader,
  SheetTitle,
} from '@/components/ui/sheet'
import {
  Table,
  TableBody,
  TableCell,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n } from '@/i18n'
import { formatCompactDuration } from '@/lib/date'
import { isCancelledStatus } from '@/components/scans/scanBuckets'
import { sortJobs, type JobSort, type SortDirection } from '@/lib/imageSort'
import { useScansStore } from '@/stores/scans'

const open = defineModel<boolean>('open', { default: false })

const { image } = defineProps<{
  image: { id: string; reference: string } | null
}>()

const scans = useScansStore()
const { t } = useTidecheckI18n()

const failedCount = computed(
  () => scans.history.filter((job) => job.status === 'FAILED').length,
)

const jobSortBy = shallowRef<JobSort>('id')
const jobSortDir = shallowRef<SortDirection>('desc')

const sortedJobs = computed(() =>
  sortJobs(scans.history, jobSortBy.value, jobSortDir.value),
)

function toggleJobSort(column: JobSort): void {
  if (jobSortBy.value === column) {
    jobSortDir.value = jobSortDir.value === 'asc' ? 'desc' : 'asc'
  } else {
    jobSortBy.value = column
    jobSortDir.value = column === 'id' || column === 'started' || column === 'duration' ? 'desc' : 'asc'
  }
}

watch(
  () => [open.value, image?.id] as const,
  ([isOpen, imageId]) => {
    if (isOpen && imageId) {
      void scans.loadHistory(imageId)
    }
  },
  { immediate: true },
)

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
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-5xl">
      <SheetHeader>
        <SheetTitle class="flex items-center gap-2">
          <History class="size-4 text-muted-foreground" aria-hidden="true" />
          {{ t('scans.historyTitle') }}
        </SheetTitle>
        <SheetDescription>{{ t('scans.historyDescription') }}</SheetDescription>
        <div class="flex flex-wrap items-center gap-2 pt-1">
          <Badge v-if="image" variant="secondary">{{ image.reference }}</Badge>
          <Badge v-if="scans.history.length" variant="outline">
            {{ t('scans.scanCount') }}: {{ scans.history.length }}
          </Badge>
          <Badge
            v-if="failedCount > 0"
            variant="outline"
            class="border-severity-critical/40 text-severity-critical"
          >
            {{ t('scans.summaryFailing') }}: {{ failedCount }}
          </Badge>
        </div>
      </SheetHeader>

      <ScrollArea class="min-h-0 flex-1 px-4 pb-6">
        <Alert v-if="scans.historyError" variant="destructive" class="mb-4">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ scans.historyError }}</AlertDescription>
        </Alert>

        <TableSkeleton v-if="scans.historyLoading" :rows="5" :columns="6" />

        <div v-else-if="scans.history.length" class="border border-border">
          <Table>
            <TableHeader>
              <TableRow class="hover:bg-transparent">
                <SortableTableHead
                  :label="'#'"
                  :active="jobSortBy === 'id'"
                  :direction="jobSortDir"
                  class="w-0"
                  @sort="toggleJobSort('id')"
                />
                <SortableTableHead
                  :label="t('scans.lastScan')"
                  :active="jobSortBy === 'status'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('status')"
                />
                <SortableTableHead
                  :label="t('schedules.scanners')"
                  :active="jobSortBy === 'scanners'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('scanners')"
                />
                <SortableTableHead
                  :label="t('scans.started')"
                  :active="jobSortBy === 'started'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('started')"
                />
                <SortableTableHead
                  :label="t('scans.duration')"
                  :active="jobSortBy === 'duration'"
                  :direction="jobSortDir"
                  class="text-right"
                  @sort="toggleJobSort('duration')"
                />
                <SortableTableHead
                  :label="t('schedules.runTrigger')"
                  :active="jobSortBy === 'trigger'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('trigger')"
                />
                <SortableTableHead
                  :label="t('scans.failureReason')"
                  :active="jobSortBy === 'failureReason'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('failureReason')"
                />
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-for="job in sortedJobs" :key="job.id">
                <TableCell class="font-mono text-xs tabular-nums text-muted-foreground">
                  {{ job.id }}
                </TableCell>
                <TableCell>
                  <Badge v-if="isCancelledStatus(job.status)" variant="outline">
                    {{ t('jobStatus.CANCELLED') }}
                  </Badge>
                  <JobStatusBadge v-else :status="job.status" :partial="job.partial" />
                </TableCell>
                <TableCell>
                  <div class="flex flex-wrap gap-1">
                    <Badge
                      v-for="scanner in job.scanners"
                      :key="scanner"
                      variant="secondary"
                    >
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
                <TableCell class="min-w-56 whitespace-normal align-top">
                  <Alert
                    v-if="job.status === 'FAILED' && job.errorMessage"
                    variant="destructive"
                    class="px-3 py-2"
                  >
                    <ShieldX aria-hidden="true" />
                    <AlertTitle>{{ t('scans.scanFailedTitle') }}</AlertTitle>
                    <AlertDescription>
                      <ScanDiagnostics :message="job.errorMessage" />
                    </AlertDescription>
                  </Alert>
                  <div
                    v-else-if="job.errorMessage"
                    class="flex flex-col gap-1 text-muted-foreground"
                  >
                    <span class="label-micro">{{ t('scans.warnings') }}</span>
                    <ScanDiagnostics :message="job.errorMessage" />
                  </div>
                  <span v-else class="text-xs text-muted-foreground">{{ t('common.noValue') }}</span>
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </div>

        <Empty v-else class="border border-dashed border-border py-12">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <History aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('scans.historyEmpty') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>
      </ScrollArea>
    </SheetContent>
  </Sheet>
</template>

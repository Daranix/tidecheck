<script setup lang="ts">
import { AlertCircle, History } from '@lucide/vue'
import { computed, shallowRef } from 'vue'
import type { ScheduleView } from '@/api/types'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import SortableTableHead from '@/components/shared/SortableTableHead.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  Empty,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { ScrollArea } from '@/components/ui/scroll-area'
import {
  Table,
  TableBody,
  TableCell,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n, type AppLocale } from '@/i18n'
import { formatScanDuration } from '@/lib/date'
import { sortJobs, type JobSort, type SortDirection } from '@/lib/imageSort'
import { useSchedulesStore } from '@/stores/schedules'

const open = defineModel<boolean>('open', { default: false })

const { schedule } = defineProps<{
  schedule: ScheduleView | null
}>()

const schedules = useSchedulesStore()
const { t, locale } = useTidecheckI18n()

const currentLocale = computed(() => (locale.value === 'es' ? 'es' : 'en') as AppLocale)

const jobSortBy = shallowRef<JobSort>('id')
const jobSortDir = shallowRef<SortDirection>('desc')

const sortedJobs = computed(() =>
  sortJobs(schedules.runs, jobSortBy.value, jobSortDir.value),
)

function toggleJobSort(column: JobSort): void {
  if (jobSortBy.value === column) {
    jobSortDir.value = jobSortDir.value === 'asc' ? 'desc' : 'asc'
  } else {
    jobSortBy.value = column
    jobSortDir.value = column === 'id' || column === 'started' || column === 'duration' ? 'desc' : 'asc'
  }
}
</script>

<template>
  <Dialog v-model:open="open">
    <DialogContent class="sm:max-w-2xl">
      <DialogHeader>
        <DialogTitle>{{ t('schedules.runsTitle') }}</DialogTitle>
        <DialogDescription>
          {{ t('schedules.runsDescription', { name: schedule?.name ?? '' }) }}
        </DialogDescription>
      </DialogHeader>

      <ScrollArea class="min-h-0 max-h-[65vh]">
        <Alert v-if="schedules.runsError" variant="destructive" class="mb-4">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ schedules.runsError }}</AlertDescription>
        </Alert>

        <TableSkeleton v-if="schedules.runsLoading" :rows="4" :columns="4" />

        <DataTableContainer
          v-else-if="schedules.runs.length"
          :aria-label="t('schedules.runsTitle')"
        >
          <Table>
            <TableHeader>
              <TableRow>
                <SortableTableHead
                  :label="'#'"
                  :active="jobSortBy === 'id'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('id')"
                />
                <SortableTableHead
                  :label="t('schedules.runStatus')"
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
                  :label="t('schedules.runStarted')"
                  :active="jobSortBy === 'started'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('started')"
                />
                <SortableTableHead
                  :label="t('schedules.runDuration')"
                  :active="jobSortBy === 'duration'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('duration')"
                />
                <SortableTableHead
                  :label="t('schedules.runTrigger')"
                  :active="jobSortBy === 'trigger'"
                  :direction="jobSortDir"
                  @sort="toggleJobSort('trigger')"
                />
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-for="run in sortedJobs" :key="run.id">
                <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
                  #{{ run.id }}
                </TableCell>
                <TableCell>
                  <div class="flex flex-col gap-1">
                    <JobStatusBadge :status="run.status" :partial="run.partial" />
                    <span v-if="run.errorMessage" class="max-w-xs truncate text-xs text-destructive" :title="run.errorMessage">
                      {{ run.errorMessage }}
                    </span>
                  </div>
                </TableCell>
                <TableCell>
                  <div class="flex flex-wrap gap-1">
                    <Badge
                      v-for="scanner in run.scanners"
                      :key="scanner"
                      variant="secondary"
                      class="font-mono text-xs"
                    >
                      {{ scanner }}
                    </Badge>
                  </div>
                </TableCell>
                <TableCell class="text-xs">
                  <TimestampCell :value="run.startedAt ?? run.createdAt" mode="relative" />
                </TableCell>
                <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
                  {{
                    formatScanDuration(
                      run.startedAt,
                      run.finishedAt,
                      currentLocale,
                      t('common.durationLessThanSecond'),
                    ) ?? t('common.noValue')
                  }}
                </TableCell>
                <TableCell class="font-mono text-xs text-muted-foreground">
                  {{ run.triggeredBy }}
                </TableCell>
              </TableRow>
            </TableBody>
          </Table>
        </DataTableContainer>

        <Empty v-else class="border border-dashed border-border py-12">
          <EmptyHeader>
            <EmptyMedia variant="icon">
              <History aria-hidden="true" />
            </EmptyMedia>
            <EmptyTitle>{{ t('schedules.noRuns') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>
      </ScrollArea>
    </DialogContent>
  </Dialog>
</template>

<script setup lang="ts">
import { AlertCircle, History } from '@lucide/vue'
import { computed } from 'vue'
import type { ScheduleView } from '@/api/types'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import {
  Empty,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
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
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n, type AppLocale } from '@/i18n'
import { formatScanDuration } from '@/lib/date'
import { useSchedulesStore } from '@/stores/schedules'

const open = defineModel<boolean>('open', { default: false })

const { schedule } = defineProps<{
  schedule: ScheduleView | null
}>()

const schedules = useSchedulesStore()
const { t, locale } = useTidecheckI18n()

const currentLocale = computed(() => (locale.value === 'es' ? 'es' : 'en') as AppLocale)
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-2xl">
      <SheetHeader>
        <SheetTitle>{{ t('schedules.runsTitle') }}</SheetTitle>
        <SheetDescription>
          {{ t('schedules.runsDescription', { name: schedule?.name ?? '' }) }}
        </SheetDescription>
      </SheetHeader>

      <ScrollArea class="flex-1 px-4 pb-6">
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
                <TableHead>#</TableHead>
                <TableHead>{{ t('schedules.runStatus') }}</TableHead>
                <TableHead>{{ t('schedules.scanners') }}</TableHead>
                <TableHead>{{ t('schedules.runStarted') }}</TableHead>
                <TableHead>{{ t('schedules.runDuration') }}</TableHead>
                <TableHead>{{ t('schedules.runTrigger') }}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-for="run in schedules.runs" :key="run.id">
                <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
                  #{{ run.id }}
                </TableCell>
                <TableCell>
                  <div class="flex flex-col gap-1">
                    <JobStatusBadge :status="run.status" />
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
    </SheetContent>
  </Sheet>
</template>

<script setup lang="ts">
import { AlertCircle, History } from '@lucide/vue'
import { computed, watch } from 'vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import ScanDiagnostics from '@/components/shared/ScanDiagnostics.vue'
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
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n, type AppLocale } from '@/i18n'
import { formatScanDuration } from '@/lib/date'
import { useScansStore } from '@/stores/scans'

const open = defineModel<boolean>('open', { default: false })

const { image } = defineProps<{
  image: { id: number; reference: string } | null
}>()

const scans = useScansStore()
const { t, locale } = useTidecheckI18n()

const currentLocale = computed(() => (locale.value === 'es' ? 'es' : 'en') as AppLocale)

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
    formatScanDuration(
      job.startedAt ?? job.createdAt,
      job.finishedAt,
      currentLocale.value,
      t('common.durationLessThanSecond'),
    ) ?? t('common.noValue')
  )
}
</script>

<template>
  <Sheet v-model:open="open">
    <SheetContent class="sm:max-w-4xl">
      <SheetHeader>
        <SheetTitle>{{ t('scans.historyTitle') }}</SheetTitle>
        <SheetDescription>
          {{ t('scans.historyDescription', { reference: image?.reference ?? '' }) }}
        </SheetDescription>
      </SheetHeader>

      <ScrollArea class="flex-1 px-4 pb-6">
        <Alert v-if="scans.historyError" variant="destructive" class="mb-4">
          <AlertCircle aria-hidden="true" />
          <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
          <AlertDescription>{{ scans.historyError }}</AlertDescription>
        </Alert>

        <TableSkeleton v-if="scans.historyLoading" :rows="5" :columns="6" />

        <DataTableContainer
          v-else-if="scans.history.length"
          :aria-label="t('scans.historyTitle')"
        >
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>#</TableHead>
                <TableHead>{{ t('scans.lastScan') }}</TableHead>
                <TableHead>{{ t('schedules.scanners') }}</TableHead>
                <TableHead>{{ t('scans.started') }}</TableHead>
                <TableHead>{{ t('scans.duration') }}</TableHead>
                <TableHead>{{ t('schedules.runTrigger') }}</TableHead>
                <TableHead>{{ t('scans.failureReason') }}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              <TableRow v-for="job in scans.history" :key="job.id">
                <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
                  #{{ job.id }}
                </TableCell>
                <TableCell>
                  <JobStatusBadge :status="job.status" />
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
                <TableCell class="text-xs">
                  <TimestampCell :value="job.startedAt ?? job.createdAt" mode="relative" />
                </TableCell>
                <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
                  {{ duration(job) }}
                </TableCell>
                <TableCell class="font-mono text-xs text-muted-foreground">
                  {{ job.triggeredBy }}
                </TableCell>
                <TableCell class="max-w-md align-top">
                  <Alert
                    v-if="job.status === 'FAILED' && job.errorMessage"
                    variant="destructive"
                    class="px-3 py-2"
                  >
                    <AlertCircle aria-hidden="true" />
                    <AlertTitle>{{ t('scans.failureReason') }}</AlertTitle>
                    <AlertDescription>
                      <ScanDiagnostics :message="job.errorMessage" />
                    </AlertDescription>
                  </Alert>
                  <div v-else-if="job.errorMessage" class="flex flex-col gap-1 text-muted-foreground">
                    <span class="text-xs font-medium">{{ t('scans.warnings') }}</span>
                    <ScanDiagnostics :message="job.errorMessage" />
                  </div>
                  <span v-else class="text-xs text-muted-foreground">{{ t('common.noValue') }}</span>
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
            <EmptyTitle>{{ t('scans.historyEmpty') }}</EmptyTitle>
          </EmptyHeader>
        </Empty>
      </ScrollArea>
    </SheetContent>
  </Sheet>
</template>

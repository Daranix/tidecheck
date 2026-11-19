<script setup lang="ts">
import { Container, History, Play } from '@lucide/vue'
import { useMediaQuery } from '@vueuse/core'
import { computed } from 'vue'
import type { ImageScanOverviewView, JobView } from '@/api/types'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import JobStatusBadge from '@/components/shared/JobStatusBadge.vue'
import ScanDiagnostics from '@/components/shared/ScanDiagnostics.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { Empty, EmptyHeader, EmptyMedia, EmptyTitle } from '@/components/ui/empty'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n } from '@/i18n'
import { formatCompactDuration } from '@/lib/date'
import { matchesScanFilter, type ScanFilter } from '@/lib/scanFilters'

const { items, loading = false, filter = 'all' } = defineProps<{
  items: readonly ImageScanOverviewView[]
  loading?: boolean
  filter?: ScanFilter
}>()

const emit = defineEmits<{
  history: [item: ImageScanOverviewView]
  scan: [item: ImageScanOverviewView]
}>()

const { t } = useTidecheckI18n()

/** Below `md` the table collapses into stacked rows so status and reason stay visible. */
const isCompact = useMediaQuery('(max-width: 767px)')

const visibleItems = computed(() => items.filter((item) => matchesScanFilter(item, filter)))

function sourceLabel(item: ImageScanOverviewView): string {
  return item.sourceType === 'ARCHIVE' ? t('scans.sourceArchive') : t('scans.sourceRegistry')
}

function duration(job: JobView): string {
  return (
    formatCompactDuration(
      job.startedAt ?? job.createdAt,
      job.finishedAt,
      t('common.durationLessThanSecond'),
    ) ?? t('common.noValue')
  )
}

function isFailed(item: ImageScanOverviewView): boolean {
  return item.lastJob?.status === 'FAILED'
}
</script>

<template>
  <Card v-if="loading && !items.length">
    <TableSkeleton :rows="5" :columns="6" />
  </Card>

  <template v-else-if="visibleItems.length">
    <!-- Desktop: full table. -->
    <div v-if="!isCompact">
      <DataTableContainer :aria-label="t('scans.imagesTitle')">
        <Table>
          <TableHeader>
            <TableRow class="hover:bg-transparent">
              <TableHead>{{ t('scans.reference') }}</TableHead>
              <TableHead>{{ t('scans.architecture') }}</TableHead>
              <TableHead>{{ t('scans.source') }}</TableHead>
              <TableHead>{{ t('scans.lastScan') }}</TableHead>
              <TableHead class="text-right">{{ t('scans.scanCount') }}</TableHead>
              <TableHead>{{ t('scans.started') }}</TableHead>
              <TableHead class="text-right">{{ t('scans.duration') }}</TableHead>
              <TableHead class="w-0 text-right">
                <span class="sr-only">{{ t('common.actions') }}</span>
              </TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            <TableRow v-for="item in visibleItems" :key="item.imageId">
              <TableCell class="max-w-[24rem] whitespace-normal">
                <div class="flex flex-col gap-1">
                  <button
                    type="button"
                    class="w-fit max-w-full truncate text-left font-mono text-xs font-medium text-foreground underline-offset-4 hover:text-primary hover:underline"
                    @click="emit('history', item)"
                  >
                    {{ item.reference }}
                  </button>
                  <ScanDiagnostics
                    v-if="isFailed(item) && item.lastJob?.errorMessage"
                    :message="item.lastJob.errorMessage"
                    truncate
                    class="text-severity-critical"
                  />
                </div>
              </TableCell>
              <TableCell>
                <Badge variant="outline">{{ item.architecture }}</Badge>
              </TableCell>
              <TableCell>
                <span class="label-micro">{{ sourceLabel(item) }}</span>
              </TableCell>
              <TableCell>
                <JobStatusBadge v-if="item.lastJob" :status="item.lastJob.status" />
                <span v-else class="label-micro">{{ t('scans.neverScanned') }}</span>
              </TableCell>
              <TableCell class="text-right font-mono text-xs tabular-nums text-muted-foreground">
                {{ item.scanCount }}
              </TableCell>
              <TableCell class="text-xs">
                <TimestampCell
                  v-if="item.lastJob"
                  :value="item.lastJob.startedAt ?? item.lastJob.createdAt"
                  mode="relative"
                />
                <span v-else class="text-muted-foreground">{{ t('common.noValue') }}</span>
              </TableCell>
              <TableCell class="text-right font-mono text-xs tabular-nums text-muted-foreground">
                {{ item.lastJob ? duration(item.lastJob) : t('common.noValue') }}
              </TableCell>
              <TableCell class="text-right">
                <div class="flex justify-end gap-1">
                  <Button
                    type="button"
                    variant="ghost"
                    size="icon-sm"
                    :aria-label="t('scans.openHistory', { reference: item.reference })"
                    :title="t('scans.history')"
                    @click="emit('history', item)"
                  >
                    <History aria-hidden="true" />
                  </Button>
                  <Button
                    type="button"
                    variant="outline"
                    size="icon-sm"
                    :aria-label="t('scans.startScan', { reference: item.reference })"
                    :title="t('scans.scanNow')"
                    @click="emit('scan', item)"
                  >
                    <Play aria-hidden="true" />
                  </Button>
                </div>
              </TableCell>
            </TableRow>
          </TableBody>
        </Table>
      </DataTableContainer>
    </div>

    <!-- Compact: stacked rows keep status, reason and actions on screen. -->
    <ul v-else class="flex flex-col gap-3">
      <li
        v-for="item in visibleItems"
        :key="item.imageId"
        class="border border-border bg-card"
      >
        <div class="flex items-start justify-between gap-3 px-3 py-2.5">
          <div class="flex min-w-0 flex-col gap-1">
            <button
              type="button"
              class="max-w-full truncate text-left font-mono text-xs font-medium text-foreground underline-offset-4 hover:text-primary hover:underline"
              @click="emit('history', item)"
            >
              {{ item.reference }}
            </button>
            <span class="font-mono text-[10px] tracking-wide text-muted-foreground">
              {{ item.architecture }} · {{ sourceLabel(item) }}
              <template v-if="item.scanCount > 0">
                · {{ item.scanCount }} {{ t('scans.scanCount') }}
              </template>
            </span>
          </div>
          <JobStatusBadge v-if="item.lastJob" :status="item.lastJob.status" />
          <span v-else class="label-micro shrink-0">{{ t('scans.neverScanned') }}</span>
        </div>

        <div
          v-if="isFailed(item) && item.lastJob?.errorMessage"
          class="border-t border-border bg-severity-critical-bg/50 px-3 py-2 text-severity-critical"
        >
          <ScanDiagnostics :message="item.lastJob.errorMessage" />
        </div>

        <div
          class="flex items-center justify-between gap-3 border-t border-border/80 px-3 py-2"
        >
          <div class="flex min-w-0 items-center gap-3 font-mono text-[11px] text-muted-foreground">
            <TimestampCell
              v-if="item.lastJob"
              :value="item.lastJob.startedAt ?? item.lastJob.createdAt"
              mode="relative"
            />
            <span v-if="item.lastJob" class="tabular-nums">{{ duration(item.lastJob) }}</span>
          </div>
          <div class="flex shrink-0 gap-1">
            <Button
              type="button"
              variant="ghost"
              size="icon-sm"
              :aria-label="t('scans.openHistory', { reference: item.reference })"
              :title="t('scans.history')"
              @click="emit('history', item)"
            >
              <History aria-hidden="true" />
            </Button>
            <Button
              type="button"
              variant="outline"
              size="icon-sm"
              :aria-label="t('scans.startScan', { reference: item.reference })"
              :title="t('scans.scanNow')"
              @click="emit('scan', item)"
            >
              <Play aria-hidden="true" />
            </Button>
          </div>
        </div>
      </li>
    </ul>
  </template>

  <Empty v-else class="border border-dashed border-border bg-card py-12">
    <EmptyHeader>
      <EmptyMedia variant="icon">
        <Container aria-hidden="true" />
      </EmptyMedia>
      <EmptyTitle>
        {{ items.length ? t('scans.filterEmpty') : t('images.empty') }}
      </EmptyTitle>
    </EmptyHeader>
  </Empty>
</template>

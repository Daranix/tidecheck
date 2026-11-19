<script setup lang="ts">
import { Container, History, Play } from '@lucide/vue'
import { computed } from 'vue'
import type { ImageScanOverviewView } from '@/api/types'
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
import { useTidecheckI18n, type AppLocale } from '@/i18n'
import { formatScanDuration } from '@/lib/date'

const { items, loading = false } = defineProps<{
  items: ImageScanOverviewView[]
  loading?: boolean
}>()

const emit = defineEmits<{
  history: [item: ImageScanOverviewView]
  scan: [item: ImageScanOverviewView]
}>()

const { t, locale } = useTidecheckI18n()

const currentLocale = computed(() => (locale.value === 'es' ? 'es' : 'en') as AppLocale)

function duration(item: ImageScanOverviewView): string {
  const job = item.lastJob
  if (!job) return t('common.noValue')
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
  <Card v-if="loading && !items.length">
    <TableSkeleton :rows="5" :columns="8" />
  </Card>

  <DataTableContainer
    v-else-if="items.length"
    :aria-label="t('scans.imagesTitle')"
  >
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>{{ t('scans.reference') }}</TableHead>
          <TableHead>{{ t('scans.architecture') }}</TableHead>
          <TableHead>{{ t('scans.source') }}</TableHead>
          <TableHead>{{ t('scans.lastScan') }}</TableHead>
          <TableHead>{{ t('scans.started') }}</TableHead>
          <TableHead>{{ t('scans.duration') }}</TableHead>
          <TableHead>{{ t('scans.scanCount') }}</TableHead>
          <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        <TableRow v-for="item in items" :key="item.imageId">
          <TableCell class="font-mono text-xs font-medium text-foreground">
            {{ item.reference }}
          </TableCell>
          <TableCell>
            <Badge variant="outline" class="font-mono">{{ item.architecture }}</Badge>
          </TableCell>
          <TableCell>
            <Badge variant="secondary">
              {{ item.sourceType === 'ARCHIVE' ? t('scans.sourceArchive') : t('scans.sourceRegistry') }}
            </Badge>
          </TableCell>
          <TableCell>
            <div class="flex flex-col gap-1">
              <span v-if="!item.lastJob" class="text-xs text-muted-foreground">
                {{ t('scans.neverScanned') }}
              </span>
              <template v-else>
                <JobStatusBadge :status="item.lastJob.status" />
                <button
                  v-if="item.lastJob.status === 'FAILED' && item.lastJob.errorMessage"
                  type="button"
                  class="text-left"
                  @click="emit('history', item)"
                >
                  <ScanDiagnostics :message="item.lastJob.errorMessage" truncate />
                </button>
              </template>
            </div>
          </TableCell>
          <TableCell class="text-xs">
            <TimestampCell
              v-if="item.lastJob"
              :value="item.lastJob.startedAt ?? item.lastJob.createdAt"
              mode="relative"
            />
            <span v-else class="text-muted-foreground">{{ t('common.noValue') }}</span>
          </TableCell>
          <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
            {{ duration(item) }}
          </TableCell>
          <TableCell class="font-mono text-xs text-muted-foreground tabular-nums">
            {{ item.scanCount }}
          </TableCell>
          <TableCell class="text-right">
            <div class="flex justify-end gap-2">
              <Button
                type="button"
                variant="ghost"
                size="sm"
                @click="emit('history', item)"
              >
                <History data-icon="inline-start" aria-hidden="true" />
                {{ t('scans.history') }}
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                @click="emit('scan', item)"
              >
                <Play data-icon="inline-start" aria-hidden="true" />
                {{ t('scans.scanNow') }}
              </Button>
            </div>
          </TableCell>
        </TableRow>
      </TableBody>
    </Table>
  </DataTableContainer>

  <Empty v-else class="border border-dashed border-border bg-card py-12">
    <EmptyHeader>
      <EmptyMedia variant="icon">
        <Container aria-hidden="true" />
      </EmptyMedia>
      <EmptyTitle>{{ t('images.empty') }}</EmptyTitle>
    </EmptyHeader>
  </Empty>
</template>

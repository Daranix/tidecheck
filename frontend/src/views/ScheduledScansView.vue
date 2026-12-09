<script setup lang="ts">
import {
  AlertCircle,
  CalendarClock,
  History,
  Pencil,
  Play,
  Plus,
  Trash2,
} from '@lucide/vue'
import { storeToRefs } from 'pinia'
import { computed, shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import type { ScheduleView } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import ScheduleFormSheet from '@/components/schedules/ScheduleFormSheet.vue'
import ScheduleRunsSheet from '@/components/schedules/ScheduleRunsSheet.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import SortableTableHead from '@/components/shared/SortableTableHead.vue'
import TablePagination from '@/components/shared/TablePagination.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import {
  Empty,
  EmptyContent,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { Switch } from '@/components/ui/switch'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useListData } from '@/composables/useListData'
import { useListQuery } from '@/composables/useListQuery'
import { usePagination } from '@/composables/usePagination'
import { useTidecheckI18n } from '@/i18n'
import { useImagesStore } from '@/stores/images'
import { useSchedulesStore } from '@/stores/schedules'

type ScheduleSort = 'name' | 'image' | 'cron' | 'scanners' | 'enabled' | 'nextRun' | 'lastRun'
const SCHEDULE_SORTS: readonly ScheduleSort[] = [
  'name',
  'image',
  'cron',
  'scanners',
  'enabled',
  'nextRun',
  'lastRun',
]

const schedules = useSchedulesStore()
const images = useImagesStore()
const { t } = useTidecheckI18n()

const formOpen = shallowRef(false)
const editingSchedule = shallowRef<ScheduleView | null>(null)
const runsOpen = shallowRef(false)
const runsTarget = shallowRef<ScheduleView | null>(null)
const deleteDialogOpen = shallowRef(false)
const deleteTarget = shallowRef<ScheduleView | null>(null)
const deleting = shallowRef(false)

const imageReferences = computed(() => {
  const map = new Map<string, string>()
  for (const image of images.items) {
    map.set(image.id, image.reference)
  }
  return map
})

const listQuery = useListQuery({
  sorts: SCHEDULE_SORTS,
  defaultSort: 'name',
  defaultDir: 'asc',
  directionFor: (column) =>
    column === 'nextRun' || column === 'lastRun' || column === 'enabled' ? 'desc' : 'asc',
})
const { sortBy, sortDir, page, pageSize } = listQuery

const schedulesState = storeToRefs(schedules)
const { data, pending, error } = useListData(
  listQuery,
  {
    pageData: schedulesState.pageData,
    loading: schedulesState.loading,
    status: schedulesState.status,
    error: schedulesState.error,
    refresh: schedules.refresh,
    clear: schedules.clear,
  },
  {
    load: (params) => schedules.loadWithQuery(params),
    initial: () => [images.load()],
  },
)

function compareSchedules(a: ScheduleView, b: ScheduleView, col: ScheduleSort): number {
  switch (col) {
    case 'name':
      return a.name.localeCompare(b.name)
    case 'image': {
      const refA = a.imageId === null
        ? t('schedules.allImages')
        : (imageReferences.value.get(a.imageId) ?? `#${a.imageId}`)
      const refB = b.imageId === null
        ? t('schedules.allImages')
        : (imageReferences.value.get(b.imageId) ?? `#${b.imageId}`)
      return refA.localeCompare(refB)
    }
    case 'cron':
      return a.cron.localeCompare(b.cron)
    case 'scanners':
      return a.scanners.join(',').localeCompare(b.scanners.join(','))
    case 'enabled':
      return Number(a.enabled) - Number(b.enabled)
    case 'nextRun':
      return (a.nextRunAt ?? '').localeCompare(b.nextRunAt ?? '')
    case 'lastRun':
      return (a.lastRunAt ?? '').localeCompare(b.lastRunAt ?? '')
  }
}

const sortedSchedules = computed(() => {
  const dir = sortDir.value === 'asc' ? 1 : -1
  return [...schedules.items].sort((a, b) => {
    const diff = compareSchedules(a, b, sortBy.value)
    if (diff !== 0) return diff * dir
    return a.name.localeCompare(b.name) || a.id.localeCompare(b.id)
  })
})

const {
  totalItems,
  totalPages,
  paginatedItems,
} = usePagination(
  sortedSchedules,
  100,
  computed(() => data.value.totalItems),
  { page, pageSize },
)

function toggleSort(column: ScheduleSort): void {
  listQuery.setSort(column)
}

function onPageChange(nextPage: number): void {
  listQuery.setPage(nextPage)
}

function openCreate(): void {
  editingSchedule.value = null
  formOpen.value = true
}

function openEdit(schedule: ScheduleView): void {
  editingSchedule.value = schedule
  formOpen.value = true
}

async function openRuns(schedule: ScheduleView): Promise<void> {
  runsTarget.value = schedule
  runsOpen.value = true
  await schedules.loadRuns(schedule.id)
}

async function toggleEnabled(schedule: ScheduleView, enabled: boolean): Promise<void> {
  try {
    await schedules.update(schedule.id, {
      name: schedule.name,
      imageId: schedule.imageId,
      cron: schedule.cron,
      scanners: schedule.scanners,
      enabled,
    })
    toast.success(t('schedules.toggleSuccess'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('common.errorPrefix'))
  }
}

async function runNow(schedule: ScheduleView): Promise<void> {
  if (schedule.imageId === null && images.items.length === 0) {
    toast.error(t('images.noImagesForSelect'))
    return
  }
  try {
    const targetIds = schedule.imageId === null ? images.items.map((img) => img.id) : undefined
    await schedules.enqueueScan(schedule.imageId, schedule.scanners, targetIds)
    toast.success(t('schedules.queued'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('schedules.runNow'))
  }
}

function askDelete(schedule: ScheduleView): void {
  deleteTarget.value = schedule
  deleteDialogOpen.value = true
}

async function confirmDelete(): Promise<void> {
  if (!deleteTarget.value) return
  deleting.value = true
  try {
    await schedules.remove(deleteTarget.value.id)
    toast.success(t('schedules.removed'))
    deleteDialogOpen.value = false
    deleteTarget.value = null
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : t('common.remove'))
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader :title="t('schedules.title')" :description="t('schedules.description')">
      <template #actions>
        <Button type="button" @click="openCreate">
          <Plus data-icon="inline-start" aria-hidden="true" />
          {{ t('schedules.newSchedule') }}
        </Button>
      </template>
    </PageHeader>

    <Alert v-if="error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ error }}</AlertDescription>
    </Alert>

    <Card v-if="pending && !data.items.length">
      <TableSkeleton :rows="4" :columns="7" />
    </Card>

    <DataTableContainer
      v-else-if="data.items.length"
      :aria-label="t('schedules.title')"
    >
      <Table>
        <TableHeader>
          <TableRow>
            <SortableTableHead
              :label="t('schedules.name')"
              :active="sortBy === 'name'"
              :direction="sortDir"
              @sort="toggleSort('name')"
            />
            <SortableTableHead
              :label="t('schedules.image')"
              :active="sortBy === 'image'"
              :direction="sortDir"
              @sort="toggleSort('image')"
            />
            <SortableTableHead
              :label="t('schedules.cron')"
              :active="sortBy === 'cron'"
              :direction="sortDir"
              @sort="toggleSort('cron')"
            />
            <SortableTableHead
              :label="t('schedules.scanners')"
              :active="sortBy === 'scanners'"
              :direction="sortDir"
              @sort="toggleSort('scanners')"
            />
            <SortableTableHead
              :label="t('schedules.enabled')"
              :active="sortBy === 'enabled'"
              :direction="sortDir"
              @sort="toggleSort('enabled')"
            />
            <SortableTableHead
              :label="t('schedules.nextRun')"
              :active="sortBy === 'nextRun'"
              :direction="sortDir"
              @sort="toggleSort('nextRun')"
            />
            <SortableTableHead
              :label="t('schedules.lastRun')"
              :active="sortBy === 'lastRun'"
              :direction="sortDir"
              @sort="toggleSort('lastRun')"
            />
            <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          <TableRow v-for="schedule in paginatedItems" :key="schedule.id">
            <TableCell class="font-medium text-foreground">{{ schedule.name }}</TableCell>
            <TableCell
              class="max-w-44 truncate text-xs text-muted-foreground"
              :title="schedule.imageId === null ? t('schedules.allImages') : (imageReferences.get(schedule.imageId) ?? `#${schedule.imageId}`)"
            >
              <Badge v-if="schedule.imageId === null" variant="secondary">
                {{ t('schedules.allImages') }}
              </Badge>
              <span v-else class="font-mono">
                {{ imageReferences.get(schedule.imageId) ?? `#${schedule.imageId}` }}
              </span>
            </TableCell>
            <TableCell class="font-mono text-xs text-foreground">{{ schedule.cron }}</TableCell>
            <TableCell>
              <div class="flex flex-wrap gap-1">
                <Badge
                  v-for="scanner in schedule.scanners"
                  :key="scanner"
                  variant="secondary"
                  class="font-mono text-xs"
                >
                  {{ scanner }}
                </Badge>
              </div>
            </TableCell>
            <TableCell>
              <Switch
                :model-value="schedule.enabled"
                :aria-label="`${schedule.name} ${t('schedules.enabled')}`"
                @update:model-value="(checked) => toggleEnabled(schedule, checked)"
              />
            </TableCell>
            <TableCell class="text-xs">
              <TimestampCell :value="schedule.nextRunAt" mode="datetime" />
            </TableCell>
            <TableCell class="text-xs">
              <TimestampCell :value="schedule.lastRunAt" mode="relative" />
            </TableCell>
            <TableCell class="text-right">
              <div class="flex justify-end gap-2">
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  @click="runNow(schedule)"
                >
                  <Play data-icon="inline-start" aria-hidden="true" />
                  {{ t('schedules.runNow') }}
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  @click="openRuns(schedule)"
                >
                  <History data-icon="inline-start" aria-hidden="true" />
                  {{ t('schedules.runs') }}
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  :aria-label="t('schedules.edit')"
                  :tooltip="t('schedules.edit')"
                  @click="openEdit(schedule)"
                >
                  <Pencil aria-hidden="true" />
                </Button>
                <Button
                  type="button"
                  variant="ghost"
                  size="icon-sm"
                  class="text-destructive hover:text-destructive"
                  :aria-label="t('common.remove')"
                  :tooltip="t('common.remove')"
                  @click="askDelete(schedule)"
                >
                  <Trash2 aria-hidden="true" />
                </Button>
              </div>
            </TableCell>
          </TableRow>
        </TableBody>
      </Table>
    </DataTableContainer>

    <TablePagination
      v-if="data.items.length"
      :page="page"
      v-model:page-size="pageSize"
      :total-items="totalItems"
      :total-pages="totalPages"
      @update:page="onPageChange"
    />

    <Empty v-else-if="!pending" class="border border-dashed border-border bg-card py-12">
      <EmptyHeader>
        <EmptyMedia variant="icon">
          <CalendarClock aria-hidden="true" />
        </EmptyMedia>
        <EmptyTitle>{{ t('schedules.empty') }}</EmptyTitle>
      </EmptyHeader>
      <EmptyContent>
        <Button type="button" @click="openCreate">
          <Plus data-icon="inline-start" aria-hidden="true" />
          {{ t('schedules.newSchedule') }}
        </Button>
      </EmptyContent>
    </Empty>

    <ScheduleFormSheet v-model:open="formOpen" :schedule="editingSchedule" />
    <ScheduleRunsSheet v-model:open="runsOpen" :schedule="runsTarget" />
    <ConfirmDeleteDialog
      v-model:open="deleteDialogOpen"
      :title="t('schedules.deleteTitle')"
      :description="t('schedules.deleteDescription', { name: deleteTarget?.name ?? '' })"
      :pending="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>

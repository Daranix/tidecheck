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
import { computed, onMounted, shallowRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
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
import { usePagination } from '@/composables/usePagination'
import { useTidecheckI18n } from '@/i18n'
import {
  parseQueryDir,
  parseQueryPage,
  parseQuerySort,
  type ListQueryParams,
  type SortDirection,
} from '@/lib/imageSort'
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
const route = useRoute()
const router = useRouter()
const { t } = useTidecheckI18n()

const formOpen = shallowRef(false)
const editingSchedule = shallowRef<ScheduleView | null>(null)
const runsOpen = shallowRef(false)
const runsTarget = shallowRef<ScheduleView | null>(null)
const deleteDialogOpen = shallowRef(false)
const deleteTarget = shallowRef<ScheduleView | null>(null)
const deleting = shallowRef(false)

const imageReferences = computed(() => {
  const map = new Map<number, string>()
  for (const image of images.items) {
    map.set(image.id, image.reference)
  }
  return map
})

const hasInitialQuery = Boolean(
  route?.query?.sortBy || route?.query?.sortDir || route?.query?.page,
)
const sortBy = shallowRef<ScheduleSort>(parseQuerySort(route?.query?.sortBy, SCHEDULE_SORTS, 'name'))
const sortDir = shallowRef<SortDirection>(parseQueryDir(route?.query?.sortDir, 'asc'))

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
    return a.name.localeCompare(b.name) || a.id - b.id
  })
})

const {
  page,
  pageSize,
  totalItems,
  totalPages,
  paginatedItems,
} = usePagination(sortedSchedules, 100, computed(() => schedules.totalItems))

page.value = parseQueryPage(route?.query?.page, 1)

function buildBackendParams(): ListQueryParams {
  return {
    sortBy: sortBy.value,
    sortDir: sortDir.value,
    page: page.value,
    size: pageSize.value,
  }
}

function syncRouteAndFetch(): void {
  void router?.replace({
    query: {
      ...(route?.query ?? {}),
      sortBy: sortBy.value,
      sortDir: sortDir.value,
      page: String(page.value),
    },
  })
  void schedules.loadWithQuery(buildBackendParams())
}

function toggleSort(column: ScheduleSort): void {
  if (sortBy.value === column) {
    sortDir.value = sortDir.value === 'asc' ? 'desc' : 'asc'
  } else {
    sortBy.value = column
    sortDir.value = column === 'nextRun' || column === 'lastRun' || column === 'enabled' ? 'desc' : 'asc'
  }
  page.value = 1
  syncRouteAndFetch()
}

function onPageChange(nextPage: number): void {
  page.value = nextPage
  syncRouteAndFetch()
}

onMounted(() => {
  if (hasInitialQuery) {
    void Promise.all([schedules.loadWithQuery(buildBackendParams()), images.load()])
  } else {
    void Promise.all([schedules.load(), images.load()])
  }
})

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

    <Alert v-if="schedules.error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ schedules.error }}</AlertDescription>
    </Alert>

    <Card v-if="schedules.loading && !schedules.items.length">
      <TableSkeleton :rows="4" :columns="7" />
    </Card>

    <DataTableContainer
      v-else-if="schedules.items.length"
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
                  :title="t('schedules.edit')"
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
                  :title="t('common.remove')"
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
      v-if="schedules.items.length"
      :page="page"
      v-model:page-size="pageSize"
      :total-items="totalItems"
      :total-pages="totalPages"
      @update:page="onPageChange"
    />

    <Empty v-else class="border border-dashed border-border bg-card py-12">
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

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
import { toast } from 'vue-sonner'
import type { ScheduleView } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import ScheduleFormSheet from '@/components/schedules/ScheduleFormSheet.vue'
import ScheduleRunsSheet from '@/components/schedules/ScheduleRunsSheet.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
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
import { useTidecheckI18n } from '@/i18n'
import { useImagesStore } from '@/stores/images'
import { useSchedulesStore } from '@/stores/schedules'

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
  const map = new Map<number, string>()
  for (const image of images.items) {
    map.set(image.id, image.reference)
  }
  return map
})

onMounted(() => {
  void Promise.all([schedules.load(), images.load()])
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

async function runNow(imageId: number, scanners: string[]): Promise<void> {
  try {
    await schedules.enqueueScan(imageId, scanners)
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
            <TableHead>{{ t('schedules.name') }}</TableHead>
            <TableHead>{{ t('schedules.image') }}</TableHead>
            <TableHead>{{ t('schedules.cron') }}</TableHead>
            <TableHead>{{ t('schedules.scanners') }}</TableHead>
            <TableHead>{{ t('schedules.enabled') }}</TableHead>
            <TableHead>{{ t('schedules.nextRun') }}</TableHead>
            <TableHead>{{ t('schedules.lastRun') }}</TableHead>
            <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          <TableRow v-for="schedule in schedules.items" :key="schedule.id">
            <TableCell class="font-medium text-foreground">{{ schedule.name }}</TableCell>
            <TableCell
              class="max-w-44 truncate font-mono text-xs text-muted-foreground"
              :title="imageReferences.get(schedule.imageId) ?? `#${schedule.imageId}`"
            >
              {{ imageReferences.get(schedule.imageId) ?? `#${schedule.imageId}` }}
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
                  @click="runNow(schedule.imageId, schedule.scanners)"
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

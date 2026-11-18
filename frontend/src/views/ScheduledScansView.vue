<script setup lang="ts">
import { onMounted, shallowRef } from 'vue'
import { toast } from 'vue-sonner'
import Button from '@/components/ui/Button.vue'
import Card from '@/components/ui/Card.vue'
import PageHeader from '@/components/PageHeader.vue'
import { useDomainLabels } from '@/i18n/domain'
import { useTidecheckI18n } from '@/i18n'
import { useSchedulesStore } from '@/stores/schedules'

const schedules = useSchedulesStore()
const { t, d } = useTidecheckI18n()
const { jobStatusLabels } = useDomainLabels()
const name = shallowRef('')
const imageId = shallowRef(0)
const cron = shallowRef('0 3 * * *')
const scannerList = shallowRef('trivy,grype')
const enabled = shallowRef(true)

onMounted(() => void schedules.load())

function parseScanners(value: string): string[] {
  return value
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean)
}

async function create(): Promise<void> {
  if (!name.value.trim() || imageId.value <= 0) return
  try {
    await schedules.create({
      name: name.value.trim(),
      imageId: imageId.value,
      cron: cron.value.trim(),
      scanners: parseScanners(scannerList.value),
      enabled: enabled.value,
    })
    name.value = ''
    toast.success(t('schedules.created'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}

async function showRuns(id: number): Promise<void> {
  try {
    await schedules.loadRuns(id)
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}

async function runNow(imageIdValue: number, scanners: string[]): Promise<void> {
  try {
    await schedules.enqueueScan(imageIdValue, scanners)
    toast.success(t('schedules.queued'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}

async function remove(id: number): Promise<void> {
  try {
    await schedules.remove(id)
    toast.success(t('schedules.removed'))
  } catch (cause) {
    toast.error(cause instanceof Error ? cause.message : String(cause))
  }
}
</script>

<template>
  <div class="p-8">
    <PageHeader
      :title="t('schedules.title')"
      :description="t('schedules.description')"
    />
    <p v-if="schedules.error" role="alert" class="mb-4 text-sm text-red-600">{{ schedules.error }}</p>

    <Card class="p-5">
      <form class="grid gap-3 md:grid-cols-2" @submit.prevent="create">
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('schedules.name') }}</span>
          <input v-model="name" required class="rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('schedules.imageId') }}</span>
          <input v-model.number="imageId" type="number" min="1" required class="rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('schedules.cron') }}</span>
          <input v-model="cron" required class="rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span class="text-slate-600">{{ t('schedules.scanners') }}</span>
          <input v-model="scannerList" required class="rounded-md border border-slate-300 px-3 py-2 text-sm" />
        </label>
        <label class="flex items-center gap-2 text-sm text-slate-600">
          <input v-model="enabled" type="checkbox" class="rounded border-slate-300" />
          {{ t('schedules.enabled') }}
        </label>
        <div><Button type="submit">{{ t('schedules.create') }}</Button></div>
      </form>
    </Card>

    <Card class="mt-6 p-5">
      <p v-if="!schedules.items.length" class="text-sm text-slate-500">
        {{ t('schedules.empty') }}
      </p>
      <table v-else class="w-full text-left text-sm">
        <thead class="text-xs uppercase text-slate-400">
          <tr>
            <th class="pb-2">{{ t('schedules.name') }}</th>
            <th class="pb-2">Cron</th>
            <th class="pb-2">{{ t('schedules.nextRun') }}</th>
            <th class="pb-2">{{ t('schedules.enabled') }}</th>
            <th class="pb-2"></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="schedule in schedules.items" :key="schedule.id" class="border-t border-slate-100">
            <td class="py-2 text-slate-800">{{ schedule.name }}</td>
            <td class="py-2 font-mono text-xs text-slate-600">{{ schedule.cron }}</td>
            <td class="py-2 text-slate-500">
              {{ schedule.nextRunAt ? d(schedule.nextRunAt, 'short') : t('common.noValue') }}
            </td>
            <td class="py-2 text-slate-600">
              {{ schedule.enabled ? t('common.yes') : t('common.no') }}
            </td>
            <td class="py-2 text-right">
              <div class="flex justify-end gap-2">
                <Button variant="outline" size="sm" @click="runNow(schedule.imageId, schedule.scanners)">
                  {{ t('schedules.runNow') }}
                </Button>
                <Button variant="outline" size="sm" @click="showRuns(schedule.id)">
                  {{ t('schedules.runs') }}
                </Button>
                <Button variant="outline" size="sm" @click="remove(schedule.id)">
                  {{ t('common.remove') }}
                </Button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>

      <div v-if="schedules.runs.length" class="mt-6">
        <h2 class="text-sm font-semibold text-slate-900">{{ t('schedules.selectedRuns') }}</h2>
        <ul class="mt-3 flex flex-col gap-2">
          <li v-for="run in schedules.runs" :key="run.id" class="flex justify-between text-sm text-slate-600">
            <span>{{ t('schedules.runSummary', { id: run.id, imageId: run.imageId }) }}</span>
            <span>{{ jobStatusLabels[run.status] }}</span>
          </li>
        </ul>
      </div>
    </Card>
  </div>
</template>

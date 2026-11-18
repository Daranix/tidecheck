import { defineStore } from 'pinia'
import { shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { JobView, ScheduleInput, ScheduleView } from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'

export const useSchedulesStore = defineStore('schedules', () => {
  const selectedScheduleId = shallowRef<number | null>(null)

  const list = useAsyncData(
    ({ signal }) => apiFetch<ScheduleView[]>('/schedules', { signal }),
    {
      default: () => [] as ScheduleView[],
      immediate: false,
    },
  )

  const runsResource = useAsyncData<JobView[], JobView[], [id: number]>(
    ({ signal }, id) => apiFetch<JobView[]>(`/schedules/${id}/runs`, { signal }),
    {
      default: () => [] as JobView[],
      immediate: false,
      resetOnExecute: true,
    },
  )

  async function create(input: ScheduleInput): Promise<void> {
    await apiFetch<ScheduleView>('/schedules', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await list.refresh()
  }

  async function update(id: number, input: ScheduleInput): Promise<void> {
    await apiFetch<ScheduleView>(`/schedules/${id}`, {
      method: 'PUT',
      body: JSON.stringify(input),
    })
    await list.refresh()
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/schedules/${id}`, { method: 'DELETE' })
    if (selectedScheduleId.value === id) {
      selectedScheduleId.value = null
      runsResource.clear()
    }
    await list.refresh()
  }

  async function loadRuns(id: number): Promise<void> {
    selectedScheduleId.value = id
    await runsResource.execute(id)
  }

  async function enqueueScan(imageId: number, scanners: string[]): Promise<void> {
    await apiFetch<JobView>('/scans', {
      method: 'POST',
      body: JSON.stringify({ imageId, scanners }),
    })
    await list.refresh()
  }

  function clear(): void {
    selectedScheduleId.value = null
    list.clear()
    runsResource.clear()
  }

  return {
    items: list.data,
    runs: runsResource.data,
    selectedScheduleId,
    runsLoading: runsResource.pending,
    runsStatus: runsResource.status,
    runsError: runsResource.error,
    loading: list.pending,
    ready: list.ready,
    status: list.status,
    error: list.error,
    load: list.refresh,
    refresh: list.refresh,
    clear,
    create,
    update,
    remove,
    loadRuns,
    enqueueScan,
  }
})

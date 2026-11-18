import { defineStore } from 'pinia'
import { ref, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { JobView, ScheduleInput, ScheduleView } from '@/api/types'

export const useSchedulesStore = defineStore('schedules', () => {
  const items = ref<ScheduleView[]>([])
  const runs = ref<JobView[]>([])
  const loading = shallowRef(false)
  const error = shallowRef<string | null>(null)

  async function load(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      items.value = await apiFetch<ScheduleView[]>('/schedules')
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      loading.value = false
    }
  }

  async function create(input: ScheduleInput): Promise<void> {
    await apiFetch<ScheduleView>('/schedules', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await load()
  }

  async function update(id: number, input: ScheduleInput): Promise<void> {
    await apiFetch<ScheduleView>(`/schedules/${id}`, {
      method: 'PUT',
      body: JSON.stringify(input),
    })
    await load()
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/schedules/${id}`, { method: 'DELETE' })
    await load()
  }

  async function loadRuns(id: number): Promise<void> {
    runs.value = await apiFetch<JobView[]>(`/schedules/${id}/runs`)
  }

  async function enqueueScan(imageId: number, scanners: string[]): Promise<void> {
    await apiFetch<JobView>('/scans', {
      method: 'POST',
      body: JSON.stringify({ imageId, scanners }),
    })
    await load()
  }

  return { items, runs, loading, error, load, create, update, remove, loadRuns, enqueueScan }
})

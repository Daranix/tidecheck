import { defineStore } from 'pinia'
import { apiFetch } from '@/api/client'
import type { DashboardView } from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'

export const useDashboardStore = defineStore('dashboard', () => {
  const resource = useAsyncData(
    ({ signal }) => apiFetch<DashboardView>('/dashboard', { signal }),
    {
      default: () => null as DashboardView | null,
      immediate: false,
    },
  )

  return {
    summary: resource.data,
    loading: resource.pending,
    ready: resource.ready,
    status: resource.status,
    error: resource.error,
    load: resource.refresh,
    refresh: resource.refresh,
    clear: resource.clear,
  }
})

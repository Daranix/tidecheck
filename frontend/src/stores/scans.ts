import { defineStore } from 'pinia'
import { computed } from 'vue'
import { apiFetch } from '@/api/client'
import type { ImageScanOverviewView, JobView } from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'

export const HISTORY_LIMIT = 100

export const useScansStore = defineStore('scans', () => {
  const overviewResource = useAsyncData(
    ({ signal }) => apiFetch<ImageScanOverviewView[]>('/scans/overview', { signal }),
    {
      default: () => [] as ImageScanOverviewView[],
      immediate: false,
    },
  )

  const historyResource = useAsyncData<JobView[], JobView[], [id: number]>(
    ({ signal }, id) => apiFetch<JobView[]>(`/scans?imageId=${id}&limit=${HISTORY_LIMIT}`, { signal }),
    {
      default: () => [] as JobView[],
      immediate: false,
      resetOnExecute: true,
    },
  )

  const hasActiveJob = computed(() =>
    overviewResource.data.value.some(
      (item) => item.lastJob?.status === 'QUEUED' || item.lastJob?.status === 'RUNNING',
    ),
  )

  async function loadHistory(id: number): Promise<void> {
    await historyResource.execute(id)
  }

  async function clearHistory(id: number): Promise<void> {
    await apiFetch<{ deleted: number }>(`/scans?imageId=${id}`, { method: 'DELETE' })
    await Promise.all([historyResource.execute(id), overviewResource.refresh()])
  }

  function clear(): void {
    overviewResource.clear()
    historyResource.clear()
  }

  return {
    overview: overviewResource.data,
    overviewLoading: overviewResource.pending,
    overviewStatus: overviewResource.status,
    overviewError: overviewResource.error,
    hasActiveJob,
    history: historyResource.data,
    historyLoading: historyResource.pending,
    historyStatus: historyResource.status,
    historyError: historyResource.error,
    load: overviewResource.refresh,
    loadHistory,
    clearHistory,
    clear,
  }
})

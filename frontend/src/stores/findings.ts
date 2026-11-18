import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { FindingStatus, FindingView, Severity } from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'

export const useFindingsStore = defineStore('findings', () => {
  const severity = shallowRef<Severity | ''>('')
  const status = shallowRef<FindingStatus | ''>('')
  const imageId = shallowRef<number | null>(null)
  const searchQuery = shallowRef('')

  const queryPath = computed(() => {
    const params = new URLSearchParams()
    if (severity.value) params.set('severity', severity.value)
    if (status.value) params.set('status', status.value)
    if (imageId.value !== null && imageId.value > 0) params.set('imageId', String(imageId.value))
    return `/findings?${params.toString()}`
  })

  const list = useAsyncData(
    ({ signal }) => apiFetch<FindingView[]>(queryPath.value, { signal }),
    {
      default: () => [] as FindingView[],
      immediate: false,
    },
  )

  const filteredItems = computed(() => {
    const term = searchQuery.value.trim().toLowerCase()
    if (!term) return list.data.value
    return list.data.value.filter(
      (item) =>
        item.vulnId.toLowerCase().includes(term)
        || item.component.toLowerCase().includes(term)
        || (item.version ?? '').toLowerCase().includes(term)
        || (item.detail ?? '').toLowerCase().includes(term)
        || item.scanner.toLowerCase().includes(term),
    )
  })

  async function setStatus(id: number, next: FindingStatus): Promise<void> {
    await apiFetch<void>(`/findings/${id}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status: next }),
    })
    await list.refresh()
  }

  function clearFilters(): void {
    severity.value = ''
    status.value = ''
    imageId.value = null
    searchQuery.value = ''
  }

  return {
    items: list.data,
    filteredItems,
    severity,
    status,
    imageId,
    searchQuery,
    loading: list.pending,
    ready: list.ready,
    loadStatus: list.status,
    error: list.error,
    load: list.refresh,
    refresh: list.refresh,
    clear: list.clear,
    setStatus,
    clearFilters,
  }
})

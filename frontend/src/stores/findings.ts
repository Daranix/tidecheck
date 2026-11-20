import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import {
  normalizePageView,
  type FindingStatus,
  type FindingView,
  type PageView,
  type Severity,
} from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import type { FindingSort, SortDirection } from '@/lib/imageSort'

export const useFindingsStore = defineStore('findings', () => {
  const severity = shallowRef<Severity | ''>('')
  const status = shallowRef<FindingStatus | ''>('')
  const imageId = shallowRef<number | null>(null)
  const searchQuery = shallowRef('')
  const sortBy = shallowRef<FindingSort | ''>('')
  const sortDir = shallowRef<SortDirection | ''>('')
  const page = shallowRef<number | null>(null)
  const pageSize = shallowRef<number | null>(null)

  const queryPath = computed(() => {
    const params = new URLSearchParams()
    if (severity.value) params.set('severity', severity.value)
    if (status.value) params.set('status', status.value)
    if (imageId.value !== null && imageId.value > 0) params.set('imageId', String(imageId.value))
    if (sortBy.value) params.set('sortBy', sortBy.value)
    if (sortDir.value) params.set('sortDir', sortDir.value)
    if (page.value !== null && page.value > 0) params.set('page', String(page.value))
    if (pageSize.value !== null && pageSize.value > 0) params.set('size', String(pageSize.value))
    return `/findings?${params.toString()}`
  })

  const list = useAsyncData<PageView<FindingView> | FindingView[], PageView<FindingView>>(
    ({ signal }) => apiFetch<PageView<FindingView> | FindingView[]>(queryPath.value, { signal }),
    {
      default: () => normalizePageView<FindingView>(null),
      transform: (raw) => normalizePageView(raw),
      immediate: false,
    },
  )

  const items = computed(() => list.data.value.items)
  const totalItems = computed(() => list.data.value.totalItems)
  const totalPages = computed(() => list.data.value.totalPages)
  const currentPage = computed(() => list.data.value.page)
  const currentSize = computed(() => list.data.value.size)

  const filteredItems = computed(() => {
    const term = searchQuery.value.trim().toLowerCase()
    if (!term) return items.value
    return items.value.filter(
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
    sortBy.value = ''
    sortDir.value = ''
    page.value = null
    pageSize.value = null
  }

  return {
    items,
    pageData: list.data,
    totalItems,
    totalPages,
    currentPage,
    currentSize,
    filteredItems,
    severity,
    status,
    imageId,
    searchQuery,
    sortBy,
    sortDir,
    page,
    pageSize,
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

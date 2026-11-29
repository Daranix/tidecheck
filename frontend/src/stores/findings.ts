import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import {
  normalizePageView,
  type FindingStatus,
  type FindingView,
  type PageView,
  type Severity,
} from '@/api/types'
import { isAbortError, useAsyncData } from '@/composables/useAsyncData'
import type { FindingSort, ListQueryParams, SortDirection } from '@/lib/imageSort'

export type FindingExplanationStatus = 'idle' | 'streaming' | 'done' | 'error'

export interface FindingExplanationState {
  text: string
  status: FindingExplanationStatus
  error: string | null
}

export const useFindingsStore = defineStore('findings', () => {
  const severity = shallowRef<Severity | ''>('')
  const status = shallowRef<FindingStatus | ''>('')
  const imageId = shallowRef<number | null>(null)
  const searchQuery = shallowRef('')
  const sortBy = shallowRef<FindingSort | ''>('')
  const sortDir = shallowRef<SortDirection | ''>('')
  const page = shallowRef<number | null>(null)
  const pageSize = shallowRef<number | null>(null)

  const explanations = ref<Record<number, FindingExplanationState>>({})
  const explanationControllers = new Map<number, AbortController>()

  const queryPath = computed(() => {
    const params = new URLSearchParams()
    if (severity.value) params.set('severity', severity.value)
    if (status.value) params.set('status', status.value)
    if (imageId.value !== null && imageId.value > 0) params.set('imageId', String(imageId.value))
    if (searchQuery.value.trim()) params.set('q', searchQuery.value.trim())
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
    return items.value
  })

  async function loadWithQuery(params: ListQueryParams & { q?: string }): Promise<void> {
    searchQuery.value = params.q ?? ''
    sortBy.value = typeof params.sortBy === 'string' ? params.sortBy as FindingSort : ''
    sortDir.value = params.sortDir ?? ''
    page.value = params.page ?? 1
    pageSize.value = params.size ?? pageSize.value
    await list.refresh()
  }

  async function setStatus(id: number, next: FindingStatus): Promise<void> {
    await apiFetch<void>(`/findings/${id}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status: next }),
    })
    await list.refresh()
  }

  async function explain(id: number, options?: { force?: boolean }): Promise<void> {
    const existing = explanations.value[id]
    if (existing?.status === 'streaming') return
    if (existing?.status === 'done' && !options?.force) return

    explanationControllers.get(id)?.abort()
    const controller = new AbortController()
    explanationControllers.set(id, controller)

    explanations.value[id] = { text: '', status: 'streaming', error: null }

    try {
      const response = await fetch(`/api/findings/${id}/explain`, {
        method: 'POST',
        credentials: 'include',
        signal: controller.signal,
      })

      if (!response.ok) {
        let message = `Request failed: ${response.status}`
        try {
          const payload = (await response.json()) as { error?: string }
          if (payload.error) message = payload.error
        } catch {
          // Error responses might not carry JSON.
        }
        explanations.value[id] = { text: '', status: 'error', error: message }
        return
      }

      if (!response.body) {
        const text = await response.text()
        explanations.value[id] = { text, status: 'done', error: null }
        return
      }

      const reader = response.body.getReader()
      const decoder = new TextDecoder()
      const onAbort = () => {
        void reader.cancel().catch(() => undefined)
      }
      controller.signal.addEventListener('abort', onAbort, { once: true })

      try {
        while (true) {
          if (controller.signal.aborted) break
          const { done, value } = await reader.read()
          if (done) break
          if (value) {
            const chunk = decoder.decode(value, { stream: true })
            if (chunk) {
              const current = explanations.value[id]
              if (current) {
                current.text += chunk
              }
            }
          }
        }
      } finally {
        controller.signal.removeEventListener('abort', onAbort)
      }

      if (controller.signal.aborted) {
        const current = explanations.value[id]
        if (current) {
          current.status = 'idle'
          current.error = null
        }
        return
      }

      const tail = decoder.decode()
      if (tail) {
        const current = explanations.value[id]
        if (current) {
          current.text += tail
        }
      }

      const current = explanations.value[id]
      if (current) {
        current.status = 'done'
      }
    } catch (cause) {
      if (isAbortError(cause) || controller.signal.aborted) {
        const current = explanations.value[id]
        if (current) {
          current.status = 'idle'
          current.error = null
        }
        return
      }
      const current = explanations.value[id]
      explanations.value[id] = {
        text: current?.text ?? '',
        status: 'error',
        error: cause instanceof Error ? cause.message : String(cause),
      }
    } finally {
      if (explanationControllers.get(id) === controller) {
        explanationControllers.delete(id)
      }
    }
  }

  function stopExplanation(id: number): void {
    const controller = explanationControllers.get(id)
    if (controller) {
      controller.abort()
      explanationControllers.delete(id)
    }
    const current = explanations.value[id]
    if (current && current.status === 'streaming') {
      current.status = 'idle'
      current.error = null
    }
  }

  function resetExplanations(): void {
    for (const controller of explanationControllers.values()) {
      controller.abort()
    }
    explanationControllers.clear()
    explanations.value = {}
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
    explanations,
    loading: list.pending,
    ready: list.ready,
    loadStatus: list.status,
    error: list.error,
    load: list.refresh,
    loadWithQuery,
    refresh: list.refresh,
    clear: list.clear,
    setStatus,
    explain,
    stopExplanation,
    resetExplanations,
    clearFilters,
  }
})

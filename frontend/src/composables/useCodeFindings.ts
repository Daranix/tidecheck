import { shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { CodeFindingView, PageView } from '@/api/types'

export interface CodeFindingFilters {
  severity: string
  ignored: string
  searchQuery: string
}

export type FindingSource = 'CONTAINER' | 'CODE'

/** Loads the paginated Semgrep findings for the vulnerabilities view. */
export function useCodeFindings(filters: CodeFindingFilters) {
  const source = shallowRef<FindingSource>('CONTAINER')
  const items = shallowRef<CodeFindingView[]>([])
  const loading = shallowRef(false)
  const error = shallowRef<string | null>(null)
  const page = shallowRef(1)
  const pageSize = shallowRef(100)
  const totalItems = shallowRef(0)
  const totalPages = shallowRef(1)
  let requestId = 0

  async function load(): Promise<void> {
    const current = ++requestId
    const params = new URLSearchParams({
      page: String(page.value),
      size: String(pageSize.value),
    })
    if (filters.severity) params.set('severity', filters.severity)
    if (filters.ignored) params.set('ignored', filters.ignored)
    if (filters.searchQuery.trim()) params.set('q', filters.searchQuery.trim())

    loading.value = true
    error.value = null
    try {
      const result = await apiFetch<PageView<CodeFindingView>>(`/code-findings?${params.toString()}`)
      if (current !== requestId) return
      items.value = result.items
      totalItems.value = result.totalItems
      totalPages.value = result.totalPages
      page.value = result.page
      pageSize.value = result.size
    } catch (cause) {
      if (current === requestId) {
        error.value = cause instanceof Error ? cause.message : String(cause)
      }
    } finally {
      if (current === requestId) loading.value = false
    }
  }

  function setSource(value: FindingSource): void {
    source.value = value
    page.value = 1
  }

  return { source, items, loading, error, page, pageSize, totalItems, totalPages, load, setSource }
}

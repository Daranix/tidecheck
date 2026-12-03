import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import {
  normalizePageView,
  type CodeAnalysisDetailView,
  type CodeAnalysisFileContent,
  type CodeAnalysisJobView,
  type CodeAnalysisSummary,
  type CodeRepositoryConnectivity,
  type CodeRepositoryConnectivityInput,
  type CodeRepositoryInput,
  type CodeRepositoryView,
  type PageView,
} from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import { buildListQueryString, type ListQueryParams } from '@/lib/imageSort'

export const useCodeRepositoriesStore = defineStore('codeRepositories', () => {
  const queryParams = shallowRef<ListQueryParams>({})

  const list = useAsyncData<
    PageView<CodeRepositoryView> | CodeRepositoryView[],
    PageView<CodeRepositoryView>
  >(
    ({ signal }) =>
      apiFetch<PageView<CodeRepositoryView> | CodeRepositoryView[]>(
        `/code-repositories${buildListQueryString(queryParams.value)}`,
        { signal },
      ),
    {
      default: () => normalizePageView<CodeRepositoryView>(null),
      transform: (raw) => normalizePageView(raw),
      immediate: false,
    },
  )

  const items = computed(() => list.data.value.items)
  const totalItems = computed(() => list.data.value.totalItems)
  const totalPages = computed(() => list.data.value.totalPages)
  const currentPage = computed(() => list.data.value.page)
  const pageSize = computed(() => list.data.value.size)

  async function loadWithQuery(params: ListQueryParams): Promise<void> {
    queryParams.value = params
    await list.refresh()
  }

  async function create(input: CodeRepositoryInput): Promise<void> {
    await apiFetch<CodeRepositoryView>('/code-repositories', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await list.refresh()
  }

  async function update(id: number, input: CodeRepositoryInput): Promise<void> {
    await apiFetch<CodeRepositoryView>(`/code-repositories/${id}`, {
      method: 'PUT',
      body: JSON.stringify(input),
    })
    await list.refresh()
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/code-repositories/${id}`, { method: 'DELETE' })
    await list.refresh()
  }

  async function checkConnectivity(
    input: CodeRepositoryConnectivityInput,
  ): Promise<CodeRepositoryConnectivity> {
    return apiFetch<CodeRepositoryConnectivity>('/code-repositories/connectivity', {
      method: 'POST',
      body: JSON.stringify(input),
    })
  }

  async function runCodeAnalysis(id: number): Promise<CodeAnalysisJobView> {
    return apiFetch<CodeAnalysisJobView>(`/code-repositories/${id}/code-analysis`, {
      method: 'POST',
    })
  }

  async function loadCodeAnalysisHistory(
    id: number,
    page = 1,
    size = 100,
  ): Promise<PageView<CodeAnalysisJobView>> {
    const params = new URLSearchParams({ page: String(page), size: String(size) })
    return apiFetch<PageView<CodeAnalysisJobView>>(
      `/code-repositories/${id}/code-analysis?${params.toString()}`,
    )
  }

  async function loadCodeAnalysisDetail(
    id: number,
    jobId: number,
  ): Promise<CodeAnalysisDetailView> {
    return apiFetch<CodeAnalysisDetailView>(`/code-repositories/${id}/code-analysis/${jobId}`)
  }

  async function loadCodeAnalysisSummary(id: number): Promise<CodeAnalysisSummary> {
    return apiFetch<CodeAnalysisSummary>(`/code-repositories/${id}/code-analysis/summary`)
  }

  async function clearOldCodeAnalyses(id: number): Promise<number> {
    const result = await apiFetch<{ deleted: number }>(
      `/code-repositories/${id}/code-analysis/old`,
      { method: 'DELETE' },
    )
    return result.deleted
  }

  async function loadCodeAnalysisFile(
    id: number,
    jobId: number,
    path: string,
  ): Promise<CodeAnalysisFileContent> {
    const params = new URLSearchParams({ path })
    return apiFetch<CodeAnalysisFileContent>(
      `/code-repositories/${id}/code-analysis/${jobId}/file?${params.toString()}`,
    )
  }

  function clear(): void {
    queryParams.value = {}
    list.clear()
  }

  return {
    items,
    pageData: list.data,
    totalItems,
    totalPages,
    currentPage,
    pageSize,
    queryParams,
    loading: list.pending,
    ready: list.ready,
    status: list.status,
    error: list.error,
    load: list.refresh,
    loadWithQuery,
    refresh: list.refresh,
    clear,
    create,
    update,
    remove,
    checkConnectivity,
    runCodeAnalysis,
    loadCodeAnalysisHistory,
    loadCodeAnalysisDetail,
    loadCodeAnalysisSummary,
    clearOldCodeAnalyses,
    loadCodeAnalysisFile,
  }
})

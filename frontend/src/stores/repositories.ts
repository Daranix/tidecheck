import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import {
  normalizePageView,
  type CodeAnalysisDetailView,
  type CodeAnalysisJobView,
  type CodeSourceUpdateInput,
  type PageView,
  type RepositoryCatalogView,
  type RepositoryInput,
  type RepositorySyncView,
  type RepositoryType,
  type RepositoryView,
} from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import { buildListQueryString, type ListQueryParams } from '@/lib/imageSort'

export interface ValidationResult {
  valid: boolean
  message: string
  credentialFingerprint: string | null
}

export const useRepositoriesStore = defineStore('repositories', () => {
  const validationResults = ref<Record<number, ValidationResult>>({})
  const queryParams = shallowRef<ListQueryParams>({})

  const list = useAsyncData<PageView<RepositoryView> | RepositoryView[], PageView<RepositoryView>>(
    ({ signal }) =>
      apiFetch<PageView<RepositoryView> | RepositoryView[]>(
        `/repositories${buildListQueryString(queryParams.value)}`,
        { signal },
      ),
    {
      default: () => normalizePageView<RepositoryView>(null),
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

  const typesResource = useAsyncData(
    ({ signal }) => apiFetch<RepositoryType[]>('/repositories/types', { signal }),
    {
      default: () => [] as RepositoryType[],
      immediate: false,
    },
  )

  async function create(input: RepositoryInput): Promise<void> {
    await apiFetch<RepositoryView>('/repositories', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await list.refresh()
  }

  async function update(id: number, input: RepositoryInput): Promise<void> {
    await apiFetch<RepositoryView>(`/repositories/${id}`, {
      method: 'PUT',
      body: JSON.stringify(input),
    })
    delete validationResults.value[id]
    await list.refresh()
  }

  async function updateCodeSource(
    id: number,
    input: CodeSourceUpdateInput,
  ): Promise<RepositoryView> {
    const result = await apiFetch<RepositoryView>(`/repositories/${id}/code-source`, {
      method: 'PUT',
      body: JSON.stringify(input),
    })
    await list.refresh()
    return result
  }

  async function runCodeAnalysis(id: number): Promise<CodeAnalysisJobView> {
    return apiFetch<CodeAnalysisJobView>(`/repositories/${id}/code-analysis`, {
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
      `/repositories/${id}/code-analysis?${params.toString()}`,
    )
  }

  async function loadCodeAnalysisDetail(
    id: number,
    jobId: number,
  ): Promise<CodeAnalysisDetailView> {
    return apiFetch<CodeAnalysisDetailView>(`/repositories/${id}/code-analysis/${jobId}`)
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/repositories/${id}`, { method: 'DELETE' })
    delete validationResults.value[id]
    await list.refresh()
  }

  async function validate(id: number): Promise<ValidationResult> {
    const result = await apiFetch<ValidationResult>(`/repositories/${id}/validate`, {
      method: 'POST',
    })
    validationResults.value = {
      ...validationResults.value,
      [id]: result,
    }
    return result
  }

  async function discoverCatalog(id: number): Promise<RepositoryCatalogView> {
    return apiFetch<RepositoryCatalogView>(`/repositories/${id}/catalog`)
  }

  async function fetchImageTags(id: number, image: string): Promise<string[]> {
    const params = new URLSearchParams({ image })
    const res = await apiFetch<{ image: string; tags: string[] }>(
      `/repositories/${id}/catalog/tags?${params.toString()}`,
    )
    return res.tags ?? []
  }

  async function sync(id: number): Promise<RepositorySyncView> {
    return apiFetch<RepositorySyncView>(`/repositories/${id}/sync`, { method: 'POST' })
  }

  function clear(): void {
    queryParams.value = {}
    list.clear()
    typesResource.clear()
    validationResults.value = {}
  }

  return {
    items,
    pageData: list.data,
    totalItems,
    totalPages,
    currentPage,
    pageSize,
    queryParams,
    types: typesResource.data,
    validationResults,
    loading: list.pending,
    ready: list.ready,
    status: list.status,
    error: list.error,
    load: list.refresh,
    loadWithQuery,
    refresh: list.refresh,
    loadTypes: typesResource.refresh,
    clear,
    create,
    update,
    updateCodeSource,
    runCodeAnalysis,
    loadCodeAnalysisHistory,
    loadCodeAnalysisDetail,
    remove,
    validate,
    discoverCatalog,
    fetchImageTags,
    sync,
  }
})

import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import {
  normalizePageView,
  type ContainerRegistryInput,
  type ContainerRegistryView,
  type PageView,
  type RegistryCatalogView,
  type RegistrySyncView,
  type RegistryType,
} from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import { buildListQueryString, type ListQueryParams } from '@/lib/imageSort'

export interface ValidationResult {
  valid: boolean
  message: string
  credentialFingerprint: string | null
}

export const useRegistriesStore = defineStore('registries', () => {
  const validationResults = ref<Record<string, ValidationResult>>({})
  const queryParams = shallowRef<ListQueryParams>({})

  const list = useAsyncData<
    PageView<ContainerRegistryView> | ContainerRegistryView[],
    PageView<ContainerRegistryView>
  >(
    ({ signal }) =>
      apiFetch<PageView<ContainerRegistryView> | ContainerRegistryView[]>(
        `/registries${buildListQueryString(queryParams.value)}`,
        { signal },
      ),
    {
      default: () => normalizePageView<ContainerRegistryView>(null),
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
    ({ signal }) => apiFetch<RegistryType[]>('/registries/types', { signal }),
    {
      default: () => [] as RegistryType[],
      immediate: false,
    },
  )

  async function create(input: ContainerRegistryInput): Promise<void> {
    await apiFetch<ContainerRegistryView>('/registries', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await list.refresh()
  }

  async function update(id: string, input: ContainerRegistryInput): Promise<void> {
    await apiFetch<ContainerRegistryView>(`/registries/${id}`, {
      method: 'PUT',
      body: JSON.stringify(input),
    })
    delete validationResults.value[id]
    await list.refresh()
  }

  async function remove(id: string): Promise<void> {
    await apiFetch<void>(`/registries/${id}`, { method: 'DELETE' })
    delete validationResults.value[id]
    await list.refresh()
  }

  async function validate(id: string): Promise<ValidationResult> {
    const result = await apiFetch<ValidationResult>(`/registries/${id}/validate`, {
      method: 'POST',
    })
    validationResults.value = {
      ...validationResults.value,
      [id]: result,
    }
    return result
  }

  async function discoverCatalog(id: string): Promise<RegistryCatalogView> {
    return apiFetch<RegistryCatalogView>(`/registries/${id}/catalog`)
  }

  async function fetchImageTags(
    id: string,
    image: string,
  ): Promise<{ tags: string[]; truncated: boolean }> {
    const params = new URLSearchParams({ image })
    const res = await apiFetch<{ image: string; tags: string[]; truncated?: boolean }>(
      `/registries/${id}/catalog/tags?${params.toString()}`,
    )
    return { tags: res.tags ?? [], truncated: res.truncated ?? false }
  }

  async function sync(id: string): Promise<RegistrySyncView> {
    return apiFetch<RegistrySyncView>(`/registries/${id}/sync`, { method: 'POST' })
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
    remove,
    validate,
    discoverCatalog,
    fetchImageTags,
    sync,
  }
})

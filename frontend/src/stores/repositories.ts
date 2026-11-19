import { defineStore } from 'pinia'
import { ref } from 'vue'
import { apiFetch } from '@/api/client'
import type {
  RepositoryCatalogView,
  RepositoryInput,
  RepositorySyncView,
  RepositoryType,
  RepositoryView,
} from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'

export interface ValidationResult {
  valid: boolean
  message: string
  credentialFingerprint: string | null
}

export const useRepositoriesStore = defineStore('repositories', () => {
  const validationResults = ref<Record<number, ValidationResult>>({})

  const list = useAsyncData(
    ({ signal }) => apiFetch<RepositoryView[]>('/repositories', { signal }),
    {
      default: () => [] as RepositoryView[],
      immediate: false,
    },
  )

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

  async function sync(id: number): Promise<RepositorySyncView> {
    return apiFetch<RepositorySyncView>(`/repositories/${id}/sync`, { method: 'POST' })
  }

  function clear(): void {
    list.clear()
    typesResource.clear()
    validationResults.value = {}
  }

  return {
    items: list.data,
    types: typesResource.data,
    validationResults,
    loading: list.pending,
    ready: list.ready,
    status: list.status,
    error: list.error,
    load: list.refresh,
    refresh: list.refresh,
    loadTypes: typesResource.refresh,
    clear,
    create,
    update,
    remove,
    validate,
    discoverCatalog,
    sync,
  }
})

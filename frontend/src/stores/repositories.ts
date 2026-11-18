import { defineStore } from 'pinia'
import { ref, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { RepositoryInput, RepositoryType, RepositoryView } from '@/api/types'

export interface ValidationResult {
  valid: boolean
  message: string
  credentialFingerprint: string | null
}

export const useRepositoriesStore = defineStore('repositories', () => {
  const items = ref<RepositoryView[]>([])
  const types = shallowRef<RepositoryType[]>([])
  const loading = shallowRef(false)
  const error = shallowRef<string | null>(null)

  async function load(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      items.value = await apiFetch<RepositoryView[]>('/repositories')
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      loading.value = false
    }
  }

  async function loadTypes(): Promise<void> {
    types.value = await apiFetch<RepositoryType[]>('/repositories/types')
  }

  async function create(input: RepositoryInput): Promise<void> {
    await apiFetch<RepositoryView>('/repositories', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await load()
  }

  async function update(id: number, input: RepositoryInput): Promise<void> {
    await apiFetch<RepositoryView>(`/repositories/${id}`, {
      method: 'PUT',
      body: JSON.stringify(input),
    })
    await load()
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/repositories/${id}`, { method: 'DELETE' })
    await load()
  }

  async function validate(id: number): Promise<ValidationResult> {
    const result = await apiFetch<ValidationResult>(`/repositories/${id}/validate`, {
      method: 'POST',
    })
    return result
  }

  return { items, types, loading, error, load, loadTypes, create, update, remove, validate }
})

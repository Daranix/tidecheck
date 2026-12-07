import { defineStore } from 'pinia'
import { shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { ApiKeyView, CreateApiKeyInput, CreatedApiKeyView } from '@/api/types'

export const useApiKeysStore = defineStore('apiKeys', () => {
  const items = shallowRef<ApiKeyView[]>([])
  const loading = shallowRef(false)
  const error = shallowRef<string | null>(null)

  async function load(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      items.value = await apiFetch<ApiKeyView[]>('/api-keys')
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : 'Unable to load API keys'
      throw cause
    } finally {
      loading.value = false
    }
  }

  async function create(input: CreateApiKeyInput): Promise<CreatedApiKeyView> {
    const created = await apiFetch<CreatedApiKeyView>('/api-keys', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await load()
    return created
  }

  async function revoke(id: string): Promise<void> {
    await apiFetch<void>(`/api-keys/${id}`, {
      method: 'DELETE',
    })
    await load()
  }

  function clear(): void {
    items.value = []
    error.value = null
  }

  return {
    items,
    loading,
    error,
    load,
    create,
    revoke,
    clear,
  }
})

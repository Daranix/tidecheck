import { defineStore } from 'pinia'
import { ref, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { ImageView } from '@/api/types'

export const useImagesStore = defineStore('images', () => {
  const items = ref<ImageView[]>([])
  const loading = shallowRef(false)
  const error = shallowRef<string | null>(null)

  async function load(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      items.value = await apiFetch<ImageView[]>('/images')
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      loading.value = false
    }
  }

  async function register(reference: string, architecture: string): Promise<void> {
    await apiFetch<ImageView>('/images', {
      method: 'POST',
      body: JSON.stringify({ reference, architecture }),
    })
    await load()
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/images/${id}`, { method: 'DELETE' })
    await load()
  }

  return { items, loading, error, load, register, remove }
})

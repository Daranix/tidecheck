import { defineStore } from 'pinia'
import { apiFetch } from '@/api/client'
import type { ImageView, JobView } from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'

export const useImagesStore = defineStore('images', () => {
  const list = useAsyncData(
    ({ signal }) => apiFetch<ImageView[]>('/images', { signal }),
    {
      default: () => [] as ImageView[],
      immediate: false,
    },
  )

  async function register(reference: string, architecture: string): Promise<void> {
    await apiFetch<ImageView>('/images', {
      method: 'POST',
      body: JSON.stringify({ reference, architecture }),
    })
    await list.refresh()
  }

  async function importArchive(
    file: File,
    reference: string,
    architecture: string,
  ): Promise<ImageView> {
    const params = new URLSearchParams({ architecture })
    if (reference.trim()) {
      params.set('reference', reference.trim())
    }
    const created = await apiFetch<ImageView>(`/images/import?${params.toString()}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/octet-stream' },
      body: file,
    })
    await list.refresh()
    return created
  }

  async function triggerScan(imageId: number, scanners: string[]): Promise<JobView> {
    return await apiFetch<JobView>('/scans', {
      method: 'POST',
      body: JSON.stringify({ imageId, scanners }),
    })
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/images/${id}`, { method: 'DELETE' })
    await list.refresh()
  }

  return {
    items: list.data,
    loading: list.pending,
    ready: list.ready,
    status: list.status,
    error: list.error,
    load: list.refresh,
    refresh: list.refresh,
    clear: list.clear,
    register,
    importArchive,
    triggerScan,
    remove,
  }
})

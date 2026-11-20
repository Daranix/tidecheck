import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import { normalizePageView, type ImageView, type JobView, type PageView } from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import { buildListQueryString, type ListQueryParams } from '@/lib/imageSort'

export const useImagesStore = defineStore('images', () => {
  const queryParams = shallowRef<ListQueryParams>({})

  const list = useAsyncData<PageView<ImageView> | ImageView[], PageView<ImageView>>(
    ({ signal }) =>
      apiFetch<PageView<ImageView> | ImageView[]>(
        `/images${buildListQueryString(queryParams.value)}`,
        { signal },
      ),
    {
      default: () => normalizePageView<ImageView>(null),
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
    clear: list.clear,
    register,
    importArchive,
    triggerScan,
    remove,
  }
})

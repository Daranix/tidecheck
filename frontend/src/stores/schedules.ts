import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import { normalizePageView, type JobView, type PageView, type ScheduleInput, type ScheduleView } from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import { buildListQueryString, type ListQueryParams } from '@/lib/imageSort'

export const useSchedulesStore = defineStore('schedules', () => {
  const selectedScheduleId = shallowRef<number | null>(null)
  const queryParams = shallowRef<ListQueryParams>({})

  const list = useAsyncData<PageView<ScheduleView> | ScheduleView[], PageView<ScheduleView>>(
    ({ signal }) =>
      apiFetch<PageView<ScheduleView> | ScheduleView[]>(
        `/schedules${buildListQueryString(queryParams.value)}`,
        { signal },
      ),
    {
      default: () => normalizePageView<ScheduleView>(null),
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

  const runsResource = useAsyncData<
    PageView<JobView> | JobView[],
    PageView<JobView>,
    [id: number]
  >(
    ({ signal }, id) =>
      apiFetch<PageView<JobView> | JobView[]>(`/schedules/${id}/runs`, { signal }),
    {
      default: () => normalizePageView<JobView>(null),
      transform: (raw) => normalizePageView(raw),
      immediate: false,
      resetOnExecute: true,
    },
  )

  const runs = computed(() => runsResource.data.value.items)
  const runsTotalItems = computed(() => runsResource.data.value.totalItems)
  const runsTotalPages = computed(() => runsResource.data.value.totalPages)

  async function create(input: ScheduleInput): Promise<void> {
    await apiFetch<ScheduleView>('/schedules', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await list.refresh()
  }

  async function update(id: number, input: ScheduleInput): Promise<void> {
    await apiFetch<ScheduleView>(`/schedules/${id}`, {
      method: 'PUT',
      body: JSON.stringify(input),
    })
    await list.refresh()
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/schedules/${id}`, { method: 'DELETE' })
    if (selectedScheduleId.value === id) {
      selectedScheduleId.value = null
      runsResource.clear()
    }
    await list.refresh()
  }

  async function loadRuns(id: number): Promise<void> {
    selectedScheduleId.value = id
    await runsResource.execute(id)
  }

  async function enqueueScan(
    imageId: number | null,
    scanners: string[],
    targetImageIds: number[] = [],
  ): Promise<void> {
    const ids = imageId === null ? targetImageIds : [imageId]
    if (ids.length === 0) return
    for (const id of ids) {
      await apiFetch<JobView>('/scans', {
        method: 'POST',
        body: JSON.stringify({ imageId: id, scanners }),
      })
    }
    await list.refresh()
  }

  function clear(): void {
    selectedScheduleId.value = null
    queryParams.value = {}
    list.clear()
    runsResource.clear()
  }

  return {
    items,
    pageData: list.data,
    totalItems,
    totalPages,
    currentPage,
    pageSize,
    queryParams,
    runs,
    runsPageData: runsResource.data,
    runsTotalItems,
    runsTotalPages,
    selectedScheduleId,
    runsLoading: runsResource.pending,
    runsStatus: runsResource.status,
    runsError: runsResource.error,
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
    loadRuns,
    enqueueScan,
  }
})

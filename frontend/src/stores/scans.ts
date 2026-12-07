import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import { normalizePageView, type ImageScanOverviewView, type JobView, type PageView } from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import { buildListQueryString, type ListQueryParams } from '@/lib/imageSort'

export const HISTORY_LIMIT = 100

export const useScansStore = defineStore('scans', () => {
  const overviewParams = shallowRef<ListQueryParams>({})

  const overviewResource = useAsyncData<
    PageView<ImageScanOverviewView> | ImageScanOverviewView[],
    PageView<ImageScanOverviewView>
  >(
    ({ signal }) =>
      apiFetch<PageView<ImageScanOverviewView> | ImageScanOverviewView[]>(
        `/scans/overview${buildListQueryString(overviewParams.value)}`,
        { signal },
      ),
    {
      default: () => normalizePageView<ImageScanOverviewView>(null),
      transform: (raw) => normalizePageView(raw),
      immediate: false,
    },
  )

  const historyResource = useAsyncData<
    PageView<JobView> | JobView[],
    PageView<JobView>,
    [id: string, params?: ListQueryParams]
  >(
    ({ signal }, id, params) => {
      const extra = buildListQueryString(params).replace(/^\?/, '&')
      return apiFetch<PageView<JobView> | JobView[]>(
        `/scans?imageId=${id}&limit=${HISTORY_LIMIT}${extra}`,
        { signal },
      )
    },
    {
      default: () => normalizePageView<JobView>(null, HISTORY_LIMIT),
      transform: (raw) => normalizePageView(raw, HISTORY_LIMIT),
      immediate: false,
      resetOnExecute: true,
    },
  )

  const overview = computed(() => overviewResource.data.value.items)
  const overviewTotalItems = computed(() => overviewResource.data.value.totalItems)
  const overviewTotalPages = computed(() => overviewResource.data.value.totalPages)

  const history = computed(() => historyResource.data.value.items)
  const historyTotalItems = computed(() => historyResource.data.value.totalItems)
  const historyTotalPages = computed(() => historyResource.data.value.totalPages)

  const hasActiveJob = computed(() =>
    overview.value.some(
      (item) => item.lastJob?.status === 'QUEUED' || item.lastJob?.status === 'RUNNING',
    ),
  )

  async function loadOverviewWithQuery(params: ListQueryParams): Promise<void> {
    overviewParams.value = params
    await overviewResource.refresh()
  }

  async function loadHistory(id: string, params?: ListQueryParams): Promise<void> {
    await historyResource.execute(id, params)
  }

  async function clearHistory(id: string): Promise<void> {
    await apiFetch<{ deleted: number }>(`/scans?imageId=${id}`, { method: 'DELETE' })
    await Promise.all([historyResource.execute(id), overviewResource.refresh()])
  }

  function clear(): void {
    overviewParams.value = {}
    overviewResource.clear()
    historyResource.clear()
  }

  return {
    overview,
    overviewPageData: overviewResource.data,
    overviewTotalItems,
    overviewTotalPages,
    overviewParams,
    overviewLoading: overviewResource.pending,
    overviewStatus: overviewResource.status,
    overviewError: overviewResource.error,
    hasActiveJob,
    history,
    historyPageData: historyResource.data,
    historyTotalItems,
    historyTotalPages,
    historyLoading: historyResource.pending,
    historyStatus: historyResource.status,
    historyError: historyResource.error,
    load: overviewResource.refresh,
    loadOverviewWithQuery,
    loadHistory,
    clearHistory,
    clear,
  }
})

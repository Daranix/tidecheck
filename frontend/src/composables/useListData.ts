import { watch, type ComputedRef, type Ref } from 'vue'
import type { AsyncDataStatus } from '@/composables/useAsyncData'
import type { ListQueryParams } from '@/lib/imageSort'

/**
 * Minimal surface of a store-backed list resource. Every list store exposes the
 * `useAsyncData` state under these names, so the view keeps a single async source
 * of truth (no duplicated requests or loading flags).
 */
export interface ListResource<TData> {
  pageData: Ref<TData>
  loading: Readonly<Ref<boolean>>
  status: ComputedRef<AsyncDataStatus>
  error: ComputedRef<string | null>
  refresh: () => Promise<unknown>
  clear: () => void
}

export interface UseListDataOptions {
  /** Runs on mount and whenever the route-backed params change. */
  load: (params: ListQueryParams & { q?: string }) => Promise<unknown>
  /** Runs once, in parallel with the first list load (lookups such as types or images). */
  initial?: () => Promise<unknown>[]
}

export interface UseListDataReturn<TData> {
  data: Ref<TData>
  pending: Readonly<Ref<boolean>>
  status: ComputedRef<AsyncDataStatus>
  error: ComputedRef<string | null>
  refresh: () => Promise<void>
  clear: () => void
}

/**
 * Route-driven list loader. Watches the `params` produced by `useListQuery` and
 * reloads the store-backed list when sort, page, size or search change. This
 * replaces per-view `onMounted(load)` + manual route sync with one declarative call.
 */
export function useListData<TData>(
  query: { params: ComputedRef<ListQueryParams & { q?: string }> },
  resource: ListResource<TData>,
  options: UseListDataOptions,
): UseListDataReturn<TData> {
  let initialLoaded = false

  async function run(): Promise<void> {
    const jobs: Promise<unknown>[] = [options.load(query.params.value)]
    if (!initialLoaded) {
      initialLoaded = true
      jobs.push(...(options.initial?.() ?? []))
    }
    await Promise.all(jobs)
  }

  watch(
    () => query.params.value,
    () => {
      void run()
    },
    { immediate: true },
  )

  return {
    data: resource.pageData,
    pending: resource.loading,
    status: resource.status,
    error: resource.error,
    refresh: run,
    clear: resource.clear,
  }
}

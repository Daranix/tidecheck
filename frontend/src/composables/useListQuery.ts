import { computed, type ComputedRef, type WritableComputedRef } from 'vue'
import { useRoute, useRouter, type LocationQuery } from 'vue-router'
import {
  parseQueryDir,
  parseQueryPage,
  parseQuerySize,
  parseQuerySort,
  type ListQueryParams,
  type SortDirection,
} from '@/lib/imageSort'

export interface UseListQueryOptions<TSort extends string = string> {
  /** Sortable columns accepted from the URL. Omit for lists without sorting. */
  sorts?: readonly TSort[]
  /** Fallback column when the URL has no valid `sortBy`. Required when `sorts` is set. */
  defaultSort?: TSort
  /** Fallback direction. Defaults to `asc`. */
  defaultDir?: SortDirection
  /** Fallback page size. Defaults to `100`. */
  defaultPageSize?: number
  /** Read a `q` search term from the URL and include it in `params`. */
  searchable?: boolean
  /** Direction applied when switching to a different column. Defaults to `defaultDir`. */
  directionFor?: (column: TSort) => SortDirection
}

export interface UseListQueryReturn<TSort extends string = string> {
  sortBy: ComputedRef<TSort>
  sortDir: ComputedRef<SortDirection>
  page: WritableComputedRef<number>
  pageSize: WritableComputedRef<number>
  search: ComputedRef<string>
  params: ComputedRef<ListQueryParams & { q?: string }>
  setSort: (column: TSort) => void
  setPage: (page: number) => void
  setPageSize: (size: number) => void
  setSearch: (value: string) => void
}

function normalizeQuery(query: LocationQuery): string {
  return JSON.stringify(
    Object.keys(query)
      .sort()
      .map((key) => [key, query[key] ?? null]),
  )
}

/**
 * Keeps list state (sort, direction, page, page size and search) in the URL so it
 * survives reloads, deep links and back/forward navigation. Setters only touch the
 * query keys they own, preserving any unrelated query (filters, tabs, ...).
 *
 * The returned `params` is a computed snapshot that a loader can watch to refetch.
 */
export function useListQuery<TSort extends string = string>(
  options: UseListQueryOptions<TSort> = {},
): UseListQueryReturn<TSort> {
  const route = useRoute()
  const router = useRouter()
  const sorts = options.sorts
  const hasSort = Boolean(sorts && sorts.length > 0)
  const defaultDir = options.defaultDir ?? 'asc'
  const defaultPageSize = options.defaultPageSize ?? 100

  function updateQuery(patch: Record<string, string | undefined>): void {
    const current = route?.query ?? {}
    const next: LocationQuery = { ...current }
    for (const [key, value] of Object.entries(patch)) {
      if (value === undefined || value === '') {
        delete next[key]
      } else {
        next[key] = value
      }
    }
    if (normalizeQuery(current) === normalizeQuery(next)) return
    void router?.replace({ query: next })
  }

  const sortBy = computed<TSort>(() =>
    hasSort
      ? parseQuerySort(route?.query?.sortBy, sorts as readonly TSort[], options.defaultSort as TSort)
      : ('' as TSort),
  )
  const sortDir = computed<SortDirection>(() =>
    hasSort ? parseQueryDir(route?.query?.sortDir, defaultDir) : defaultDir,
  )
  const page = computed<number>({
    get: () => parseQueryPage(route?.query?.page, 1),
    set: (value) => updateQuery({ page: String(Math.max(1, Math.trunc(value))) }),
  })
  const pageSize = computed<number>({
    get: () => parseQuerySize(route?.query?.size, defaultPageSize),
    set: (value) =>
      updateQuery({ page: '1', size: String(Math.max(1, Math.trunc(value))) }),
  })
  const search = computed<string>(() =>
    options.searchable && typeof route?.query?.q === 'string' ? route.query.q : '',
  )

  function setSort(column: TSort): void {
    if (!hasSort) return
    const nextDir =
      sortBy.value === column
        ? sortDir.value === 'asc'
          ? 'desc'
          : 'asc'
        : (options.directionFor?.(column) ?? defaultDir)
    updateQuery({ sortBy: column, sortDir: nextDir, page: '1' })
  }

  function setPage(next: number): void {
    updateQuery({ page: String(Math.max(1, Math.trunc(next))) })
  }

  function setPageSize(next: number): void {
    updateQuery({ page: '1', size: String(Math.max(1, Math.trunc(next))) })
  }

  function setSearch(value: string): void {
    updateQuery({ q: value.trim() || undefined, page: '1' })
  }

  const params = computed<ListQueryParams & { q?: string }>(() => {
    const query = route?.query ?? {}
    const result: ListQueryParams & { q?: string } = {}

    // Only forward what the URL actually carries. Defaults stay owned by the
    // backend (page 1, size 100), so a pristine list keeps the same request URL
    // as before and the frontend never duplicates backend defaults.
    if (hasSort && (typeof query.sortBy === 'string' || typeof query.sortDir === 'string')) {
      result.sortBy = sortBy.value
      result.sortDir = sortDir.value
    }
    if (typeof query.page === 'string' && parseQueryPage(query.page, 0) > 0) {
      result.page = parseQueryPage(query.page, 1)
    }
    if (typeof query.size === 'string' && parseQuerySize(query.size, 0) > 0) {
      result.size = parseQuerySize(query.size, defaultPageSize)
    }
    if (options.searchable && search.value.trim()) {
      result.q = search.value.trim()
    }
    return result
  })

  return {
    sortBy,
    sortDir,
    page,
    pageSize,
    search,
    params,
    setSort,
    setPage,
    setPageSize,
    setSearch,
  }
}

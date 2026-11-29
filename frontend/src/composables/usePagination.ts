import { computed, shallowRef, watch, type ComputedRef, type Ref } from 'vue'

export function usePagination<T>(
  items: Ref<readonly T[]> | ComputedRef<readonly T[]>,
  defaultPageSize = 100,
  serverTotalItems?: Ref<number> | ComputedRef<number>,
  options?: { page?: Ref<number>; pageSize?: Ref<number> },
) {
  const page = options?.page ?? shallowRef(1)
  const pageSize = options?.pageSize ?? shallowRef(defaultPageSize)
  const totalItems = computed(() =>
    serverTotalItems ? Math.max(items.value.length, serverTotalItems.value) : items.value.length,
  )
  const totalPages = computed(() => Math.max(1, Math.ceil(totalItems.value / pageSize.value)))

  watch([totalPages, pageSize], () => {
    if (page.value > totalPages.value) {
      page.value = totalPages.value
    }
  })

  const paginatedItems = computed<T[]>(() => {
    if (serverTotalItems && items.value.length <= pageSize.value && totalItems.value > items.value.length) {
      return [...items.value]
    }
    const start = (page.value - 1) * pageSize.value
    return items.value.slice(start, start + pageSize.value)
  })

  return {
    page,
    pageSize,
    totalItems,
    totalPages,
    paginatedItems,
  }
}

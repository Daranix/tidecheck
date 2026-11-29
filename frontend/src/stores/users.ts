import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import {
  normalizePageView,
  type CreateUserInput,
  type PageView,
  type UpdateUserInput,
  type UserView,
} from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import type { ListQueryParams } from '@/lib/imageSort'

export interface LoadUsersParams {
  q?: string
  page?: number
  size?: number
}

export const useUsersStore = defineStore('users', () => {
  const query = shallowRef('')
  const page = shallowRef(1)
  const size = shallowRef(100)

  const list = useAsyncData<
    PageView<UserView> | UserView[],
    PageView<UserView>,
    [q: string, page: number, size: number]
  >(
    ({ signal }, q, targetPage, targetSize) => {
      const params = new URLSearchParams()
      params.set('page', String(targetPage))
      params.set('size', String(targetSize))
      if (q.trim()) {
        params.set('q', q.trim())
      }
      return apiFetch<PageView<UserView> | UserView[]>(`/users?${params.toString()}`, { signal })
    },
    {
      default: () => normalizePageView<UserView>(null),
      transform: (raw) => normalizePageView(raw),
      immediate: false,
      resetOnExecute: true,
    },
  )

  const items = computed(() => list.data.value.items)
  const totalItems = computed(() => list.data.value.totalItems)
  const totalPages = computed(() => list.data.value.totalPages)

  async function load(params?: LoadUsersParams): Promise<void> {
    if (params?.q !== undefined) query.value = params.q
    if (params?.page !== undefined) page.value = params.page
    if (params?.size !== undefined) size.value = params.size
    await list.execute(query.value, page.value, size.value)
  }

  async function loadWithQuery(params: ListQueryParams & { q?: string }): Promise<void> {
    query.value = params.q ?? ''
    page.value = params.page ?? 1
    size.value = params.size ?? size.value
    await list.execute(query.value, page.value, size.value)
  }

  async function create(input: CreateUserInput): Promise<UserView> {
    const created = await apiFetch<UserView>('/users', {
      method: 'POST',
      body: JSON.stringify(input),
    })
    await list.refresh(query.value, page.value, size.value)
    return created
  }

  async function update(id: number, input: UpdateUserInput): Promise<UserView> {
    const updated = await apiFetch<UserView>(`/users/${id}`, {
      method: 'PATCH',
      body: JSON.stringify(input),
    })
    await list.refresh(query.value, page.value, size.value)
    return updated
  }

  async function remove(id: number): Promise<void> {
    await apiFetch<void>(`/users/${id}`, { method: 'DELETE' })
    await list.refresh(query.value, page.value, size.value)
  }

  async function resetPassword(id: number, password: string): Promise<void> {
    await apiFetch<void>(`/users/${id}/password`, {
      method: 'POST',
      body: JSON.stringify({ password }),
    })
  }

  function clear(): void {
    query.value = ''
    page.value = 1
    size.value = 100
    list.clear()
  }

  return {
    query,
    page,
    size,
    items,
    pageData: list.data,
    totalItems,
    totalPages,
    loading: list.pending,
    ready: list.ready,
    status: list.status,
    error: list.error,
    load,
    loadWithQuery,
    refresh: load,
    clear,
    create,
    update,
    remove,
    resetPassword,
  }
})

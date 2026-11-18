import { defineStore } from 'pinia'
import { ref, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { FindingStatus, FindingView, Severity } from '@/api/types'

export const useFindingsStore = defineStore('findings', () => {
  const items = ref<FindingView[]>([])
  const severity = shallowRef<Severity | ''>('')
  const status = shallowRef<FindingStatus | ''>('')
  const loading = shallowRef(false)
  const error = shallowRef<string | null>(null)

  async function load(): Promise<void> {
    const params = new URLSearchParams()
    if (severity.value) params.set('severity', severity.value)
    if (status.value) params.set('status', status.value)
    loading.value = true
    error.value = null
    try {
      items.value = await apiFetch<FindingView[]>(`/findings?${params.toString()}`)
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      loading.value = false
    }
  }

  async function setStatus(id: number, next: FindingStatus): Promise<void> {
    await apiFetch<void>(`/findings/${id}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status: next }),
    })
    await load()
  }

  return { items, severity, status, loading, error, load, setStatus }
})

import { defineStore } from 'pinia'
import { ref, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type { DashboardView } from '@/api/types'

export const useDashboardStore = defineStore('dashboard', () => {
  const summary = ref<DashboardView | null>(null)
  const loading = shallowRef(false)
  const error = shallowRef<string | null>(null)

  async function load(): Promise<void> {
    loading.value = true
    error.value = null
    try {
      summary.value = await apiFetch<DashboardView>('/dashboard')
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : String(cause)
    } finally {
      loading.value = false
    }
  }

  return { summary, loading, error, load }
})

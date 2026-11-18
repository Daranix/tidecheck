import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { apiFetch } from '@/api/client'
import { useAsyncData } from '@/composables/useAsyncData'

export const useAuthStore = defineStore('auth', () => {
  const username = ref<string | null>(null)
  const initialized = ref(false)
  const isAuthenticated = computed(() => username.value !== null)

  const sessionLoader = useAsyncData(
    ({ signal }) => apiFetch<{ username: string }>('/auth/me', { signal }),
    {
      default: () => null as { username: string } | null,
      immediate: false,
    },
  )

  async function login(user: string, password: string): Promise<void> {
    const result = await apiFetch<{ username: string }>('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ username: user, password }),
    })
    username.value = result.username
    initialized.value = true
  }

  async function logout(): Promise<void> {
    await apiFetch<void>('/auth/logout', { method: 'POST' })
    username.value = null
    sessionLoader.clear()
  }

  function clearSession(): void {
    username.value = null
    initialized.value = true
    sessionLoader.clear()
  }

  async function initialize(): Promise<void> {
    if (initialized.value) return
    const result = await sessionLoader.execute()
    username.value = sessionLoader.error.value === null ? (result?.username ?? null) : null
    initialized.value = true
  }

  return { username, initialized, isAuthenticated, login, logout, clearSession, initialize }
})

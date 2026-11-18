import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { apiFetch } from '@/api/client'

export const useAuthStore = defineStore('auth', () => {
  const username = ref<string | null>(null)
  const initialized = ref(false)
  const isAuthenticated = computed(() => username.value !== null)

  async function login(user: string, password: string): Promise<void> {
    const result = await apiFetch<{ username: string }>('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ username: user, password }),
    })
    username.value = result.username
  }

  async function logout(): Promise<void> {
    await apiFetch<void>('/auth/logout', { method: 'POST' })
    username.value = null
  }

  async function initialize(): Promise<void> {
    if (initialized.value) return
    try {
      const result = await apiFetch<{ username: string }>('/auth/me')
      username.value = result.username
    } catch {
      username.value = null
    } finally {
      initialized.value = true
    }
  }

  return { username, initialized, isAuthenticated, login, logout, initialize }
})

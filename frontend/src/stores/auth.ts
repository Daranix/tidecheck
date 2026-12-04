import { defineStore } from 'pinia'
import { computed, shallowRef } from 'vue'
import { apiFetch } from '@/api/client'
import type {
  AuthConfigView,
  AuthSource,
  Role,
  SessionView,
  UpdateProfileInput,
} from '@/api/types'
import { useAsyncData } from '@/composables/useAsyncData'
import { useFindingsStore } from './findings'
import { useSettingsStore } from './settings'

const DEFAULT_AUTH_CONFIG: AuthConfigView = {
  ssoEnabled: false,
  providerName: 'Single sign-on',
}

export const useAuthStore = defineStore('auth', () => {
  const username = shallowRef<string | null>(null)
  const displayName = shallowRef<string | null>(null)
  const role = shallowRef<Role | null>(null)
  const authSource = shallowRef<AuthSource | null>(null)
  const hasPassword = shallowRef(false)
  const email = shallowRef<string | null>(null)
  const config = shallowRef<AuthConfigView | null>(null)
  const initialized = shallowRef(false)

  const isAuthenticated = computed(() => username.value !== null)
  const isAdmin = computed(() => role.value === 'ADMIN')

  const sessionLoader = useAsyncData(
    ({ signal }) => apiFetch<SessionView>('/auth/me', { signal }),
    {
      default: () => null as SessionView | null,
      immediate: false,
    },
  )

  function applySession(session: SessionView | null): void {
    if (!session?.username) {
      username.value = null
      displayName.value = null
      role.value = null
      authSource.value = null
      hasPassword.value = false
      email.value = null
      return
    }
    username.value = session.username
    displayName.value = session.displayName ?? null
    // Backward-compatible defaults when older backends or minimal test mocks omit extended fields.
    role.value = session.role ?? 'ADMIN'
    authSource.value = session.authSource ?? null
    hasPassword.value = session.hasPassword ?? true
    email.value = session.email ?? null
  }

  async function loadConfig(): Promise<AuthConfigView> {
    try {
      const loaded = await apiFetch<AuthConfigView>('/auth/config')
      config.value = {
        ssoEnabled: Boolean(loaded?.ssoEnabled),
        providerName: loaded?.providerName || DEFAULT_AUTH_CONFIG.providerName,
      }
    } catch {
      config.value = { ...DEFAULT_AUTH_CONFIG }
    }
    return config.value
  }

  async function login(user: string, password: string, rememberMe = false): Promise<void> {
    const result = await apiFetch<SessionView>('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ username: user, password, rememberMe }),
    })
    applySession(result)
    initialized.value = true
  }

  async function changePassword(currentPassword: string, newPassword: string): Promise<void> {
    const result = await apiFetch<SessionView>('/auth/password', {
      method: 'POST',
      body: JSON.stringify({ currentPassword, newPassword }),
    })
    if (result?.username) {
      username.value = result.username
      if (result.displayName !== undefined) displayName.value = result.displayName ?? null
      if (result.role !== undefined) role.value = result.role
      if (result.authSource !== undefined) authSource.value = result.authSource
      if (result.hasPassword !== undefined) hasPassword.value = result.hasPassword
      if (result.email !== undefined) email.value = result.email ?? null
    }
  }

  async function updateProfile(input: UpdateProfileInput): Promise<void> {
    const result = await apiFetch<SessionView>('/auth/profile', {
      method: 'PATCH',
      body: JSON.stringify({
        displayName: input.displayName,
        email: input.email,
      }),
    })
    if (result?.username) {
      applySession(result)
    } else {
      displayName.value = input.displayName
      email.value = input.email
    }
  }

  async function logout(): Promise<void> {
    await apiFetch<void>('/auth/logout', { method: 'POST' })
    applySession(null)
    sessionLoader.clear()
    useSettingsStore().clear()
    useFindingsStore().resetExplanations()
  }

  function clearSession(): void {
    applySession(null)
    initialized.value = true
    sessionLoader.clear()
    useSettingsStore().clear()
    useFindingsStore().resetExplanations()
  }

  async function initialize(): Promise<void> {
    if (initialized.value) return
    const result = await sessionLoader.execute()
    applySession(sessionLoader.error.value === null ? (result ?? null) : null)
    initialized.value = true
  }

  return {
    username,
    displayName,
    role,
    authSource,
    hasPassword,
    email,
    config,
    initialized,
    isAuthenticated,
    isAdmin,
    loadConfig,
    login,
    changePassword,
    updateProfile,
    logout,
    clearSession,
    initialize,
  }
})

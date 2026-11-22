import { createPinia, setActivePinia } from 'pinia'
import type { RouteLocationNormalized } from 'vue-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import { authGuard } from '@/router/guard'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/api/client', () => ({ apiFetch: vi.fn() }))

const mockedApiFetch = vi.mocked(apiFetch)

function route(
  name: string,
  fullPath: string,
  meta: { public?: boolean; adminOnly?: boolean; requiresAi?: boolean } = {},
): RouteLocationNormalized {
  return { name, fullPath, meta } as unknown as RouteLocationNormalized
}

describe('authGuard', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('redirects anonymous users to login with the original destination', async () => {
    mockedApiFetch.mockRejectedValue(new Error('unauthorized'))

    const result = await authGuard(route('images', '/images'))

    expect(result).toEqual({ name: 'login', query: { redirect: '/images' } })
  })

  it('allows authenticated users', async () => {
    mockedApiFetch.mockResolvedValue({ username: 'admin' })

    expect(await authGuard(route('dashboard', '/'))).toBe(true)
  })

  it('sends authenticated users away from the login page', async () => {
    mockedApiFetch.mockResolvedValue({ username: 'admin' })

    const result = await authGuard(route('login', '/login', { public: true }))

    expect(result).toEqual({ name: 'dashboard' })
  })

  it('allows anonymous users on public routes', async () => {
    mockedApiFetch.mockRejectedValue(new Error('unauthorized'))

    expect(await authGuard(route('login', '/login', { public: true }))).toBe(true)
  })

  it('does not re-check the session once initialized', async () => {
    mockedApiFetch.mockResolvedValue({ username: 'admin' })
    useAuthStore().initialized = true
    useAuthStore().username = null

    await authGuard(route('dashboard', '/'))

    expect(mockedApiFetch).not.toHaveBeenCalled()
  })

  it('redirects non-admins away from adminOnly routes while allowing admins', async () => {
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/auth/me') return { username: 'member', role: 'MEMBER', hasPassword: true }
      if (path === '/settings') return {}
      return {}
    })

    expect(await authGuard(route('users', '/users', { adminOnly: true }))).toEqual({
      name: 'dashboard',
    })

    setActivePinia(createPinia())
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/auth/me') return { username: 'admin', role: 'ADMIN', hasPassword: true }
      if (path === '/settings') return {}
      return {}
    })

    expect(await authGuard(route('users', '/users', { adminOnly: true }))).toBe(true)
  })

  it('redirects /ai-chat to dashboard when AI provider is disabled and allows when enabled', async () => {
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/auth/me') return { username: 'admin', role: 'ADMIN' }
      if (path === '/settings') {
        return {
          general: { defaultScanners: ['trivy', 'grype'] },
          ai: {
            mode: 'none',
            endpoint: '',
            endpointHost: null,
            modelId: '',
            apiKeyConfigured: false,
            reasoningEffort: 'medium',
            requireConfirmation: false,
          },
          capabilities: { aiChat: false, findingExplanation: false },
        }
      }
      return {}
    })

    expect(await authGuard(route('ai-chat', '/ai-chat', { requiresAi: true }))).toEqual({
      name: 'dashboard',
    })

    setActivePinia(createPinia())
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/auth/me') return { username: 'admin', role: 'ADMIN' }
      if (path === '/settings') {
        return {
          general: { defaultScanners: ['trivy'] },
          ai: {
            mode: 'openai-compatible',
            endpoint: 'https://llm.example.com/v1',
            endpointHost: 'llm.example.com',
            modelId: 'gpt-4o-mini',
            apiKeyConfigured: false,
            reasoningEffort: 'medium',
            requireConfirmation: false,
          },
          capabilities: { aiChat: true, findingExplanation: true },
        }
      }
      return {}
    })

    expect(await authGuard(route('ai-chat', '/ai-chat', { requiresAi: true }))).toBe(true)
  })
})

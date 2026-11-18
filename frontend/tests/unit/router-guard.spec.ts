import { createPinia, setActivePinia } from 'pinia'
import type { RouteLocationNormalized } from 'vue-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import { authGuard } from '@/router/guard'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/api/client', () => ({ apiFetch: vi.fn() }))

const mockedApiFetch = vi.mocked(apiFetch)

function route(name: string, fullPath: string, isPublic = false): RouteLocationNormalized {
  return { name, fullPath, meta: { public: isPublic } } as unknown as RouteLocationNormalized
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

    const result = await authGuard(route('login', '/login', true))

    expect(result).toEqual({ name: 'dashboard' })
  })

  it('allows anonymous users on public routes', async () => {
    mockedApiFetch.mockRejectedValue(new Error('unauthorized'))

    expect(await authGuard(route('login', '/login', true))).toBe(true)
  })

  it('does not re-check the session once initialized', async () => {
    mockedApiFetch.mockResolvedValue({ username: 'admin' })
    useAuthStore().initialized = true
    useAuthStore().username = null

    await authGuard(route('dashboard', '/'))

    expect(mockedApiFetch).not.toHaveBeenCalled()
  })
})

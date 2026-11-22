import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/api/client', () => ({
  apiFetch: vi.fn(),
  ApiError: class ApiError extends Error {
    constructor(
      readonly status: number,
      message: string,
      readonly fields?: Record<string, string>,
    ) {
      super(message)
    }
  },
}))

import { apiFetch } from '@/api/client'

const mockedApiFetch = vi.mocked(apiFetch)

describe('useAuthStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('authenticates on successful login with backward-compatible role defaults', async () => {
    mockedApiFetch.mockResolvedValue({ username: 'admin' })

    const auth = useAuthStore()
    await auth.login('admin', 's3cret')

    expect(auth.isAuthenticated).toBe(true)
    expect(auth.username).toBe('admin')
    expect(auth.role).toBe('ADMIN')
    expect(auth.isAdmin).toBe(true)
    expect(auth.hasPassword).toBe(true)
  })

  it('stores explicit role, authSource, hasPassword, displayName, and email from /auth/me', async () => {
    mockedApiFetch.mockResolvedValue({
      username: 'ada',
      displayName: 'Ada Lovelace',
      role: 'MEMBER',
      authSource: 'OIDC',
      hasPassword: false,
      email: 'ada@acme.test',
    })

    const auth = useAuthStore()
    await auth.initialize()

    expect(auth.isAuthenticated).toBe(true)
    expect(auth.username).toBe('ada')
    expect(auth.displayName).toBe('Ada Lovelace')
    expect(auth.role).toBe('MEMBER')
    expect(auth.isAdmin).toBe(false)
    expect(auth.authSource).toBe('OIDC')
    expect(auth.hasPassword).toBe(false)
    expect(auth.email).toBe('ada@acme.test')
  })

  it('stays anonymous when session check fails', async () => {
    mockedApiFetch.mockRejectedValue(new Error('unauthorized'))

    const auth = useAuthStore()
    await auth.initialize()

    expect(auth.isAuthenticated).toBe(false)
    expect(auth.isAdmin).toBe(false)
    expect(auth.initialized).toBe(true)
  })

  it('loads auth config and fails safe when /auth/config errors', async () => {
    mockedApiFetch
      .mockResolvedValueOnce({ ssoEnabled: true, providerName: 'Acme SSO' })
      .mockRejectedValueOnce(new Error('network down'))

    const auth = useAuthStore()
    const enabledCfg = await auth.loadConfig()
    expect(enabledCfg).toEqual({ ssoEnabled: true, providerName: 'Acme SSO' })
    expect(auth.config).toEqual({ ssoEnabled: true, providerName: 'Acme SSO' })

    const fallbackCfg = await auth.loadConfig()
    expect(fallbackCfg).toEqual({ ssoEnabled: false, providerName: 'Single sign-on' })
    expect(auth.config).toEqual({ ssoEnabled: false, providerName: 'Single sign-on' })
  })

  it('updates own profile name and email and clears fields on logout', async () => {
    mockedApiFetch
      .mockResolvedValueOnce({
        username: 'ada',
        displayName: null,
        role: 'MEMBER',
        authSource: 'LOCAL',
        hasPassword: true,
        email: 'ada@acme.test',
      })
      .mockResolvedValueOnce({
        username: 'ada',
        displayName: 'Ada Lovelace',
        role: 'MEMBER',
        authSource: 'LOCAL',
        hasPassword: true,
        email: 'ada.lovelace@acme.test',
      })
      .mockResolvedValueOnce(undefined)

    const auth = useAuthStore()
    await auth.initialize()
    await auth.updateProfile({
      displayName: 'Ada Lovelace',
      email: 'ada.lovelace@acme.test',
    })

    expect(mockedApiFetch).toHaveBeenNthCalledWith(2, '/auth/profile', {
      method: 'PATCH',
      body: JSON.stringify({
        displayName: 'Ada Lovelace',
        email: 'ada.lovelace@acme.test',
      }),
    })
    expect(auth.displayName).toBe('Ada Lovelace')
    expect(auth.email).toBe('ada.lovelace@acme.test')

    await auth.logout()
    expect(auth.displayName).toBeNull()
    expect(auth.email).toBeNull()
  })

  it('changes own password and clears extended fields on logout', async () => {
    mockedApiFetch
      .mockResolvedValueOnce({
        username: 'ada',
        role: 'MEMBER',
        authSource: 'LOCAL',
        hasPassword: true,
        email: 'ada@acme.test',
      })
      .mockResolvedValueOnce({ username: 'ada' })
      .mockResolvedValueOnce(undefined)

    const auth = useAuthStore()
    await auth.initialize()
    await auth.changePassword('old-password-123', 'new-password-456')

    expect(mockedApiFetch).toHaveBeenNthCalledWith(2, '/auth/password', {
      method: 'POST',
      body: JSON.stringify({
        currentPassword: 'old-password-123',
        newPassword: 'new-password-456',
      }),
    })
    expect(auth.role).toBe('MEMBER')
    expect(auth.hasPassword).toBe(true)

    await auth.logout()
    expect(auth.username).toBeNull()
    expect(auth.role).toBeNull()
    expect(auth.authSource).toBeNull()
    expect(auth.hasPassword).toBe(false)
    expect(auth.email).toBeNull()
  })
})

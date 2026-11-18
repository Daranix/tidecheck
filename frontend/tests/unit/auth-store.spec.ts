import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/api/client', () => ({
  apiFetch: vi.fn(),
  ApiError: class ApiError extends Error {
    constructor(readonly status: number, message: string) {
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

  it('authenticates on successful login', async () => {
    mockedApiFetch.mockResolvedValue({ username: 'admin' })

    const auth = useAuthStore()
    await auth.login('admin', 's3cret')

    expect(auth.isAuthenticated).toBe(true)
    expect(auth.username).toBe('admin')
  })

  it('stays anonymous when session check fails', async () => {
    mockedApiFetch.mockRejectedValue(new Error('unauthorized'))

    const auth = useAuthStore()
    await auth.initialize()

    expect(auth.isAuthenticated).toBe(false)
    expect(auth.initialized).toBe(true)
  })
})

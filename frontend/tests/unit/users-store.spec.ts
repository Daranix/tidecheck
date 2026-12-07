import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/api/client'
import type { PageView, UserView } from '@/api/types'
import { useUsersStore } from '@/stores/users'

vi.mock('@/api/client', () => ({ apiFetch: vi.fn() }))

const mockedApiFetch = vi.mocked(apiFetch)

const sampleUser: UserView = {
  id: '3',
  username: 'ada',
  email: 'ada@acme.test',
  role: 'MEMBER',
  status: 'ACTIVE',
  hasPassword: true,
  authSources: ['LOCAL'],
  lastLoginAt: null,
  createdAt: '2026-11-20T08:00:00Z',
  updatedAt: '2026-11-20T08:00:00Z',
}

describe('useUsersStore', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('loads paged users with query, page, and size parameters', async () => {
    const pagePayload: PageView<UserView> = {
      items: [sampleUser],
      totalItems: 1,
      totalPages: 1,
      page: 1,
      size: 25,
    }
    mockedApiFetch.mockResolvedValueOnce(pagePayload)

    const users = useUsersStore()
    await users.load({ q: 'ada', page: 1, size: 25 })

    expect(mockedApiFetch).toHaveBeenCalledWith('/users?page=1&size=25&q=ada', {
      signal: expect.any(AbortSignal),
    })
    expect(users.items).toEqual([sampleUser])
    expect(users.totalItems).toBe(1)
    expect(users.totalPages).toBe(1)
    expect(users.error).toBeNull()

    users.clear()
    expect(users.items).toEqual([])
    expect(users.query).toBe('')
    expect(users.page).toBe(1)
  })

  it('omits empty q query param and captures API errors', async () => {
    mockedApiFetch.mockRejectedValueOnce(new Error('forbidden'))

    const users = useUsersStore()
    await users.load({ q: '   ', page: 2, size: 50 })

    expect(mockedApiFetch).toHaveBeenCalledWith('/users?page=2&size=50', {
      signal: expect.any(AbortSignal),
    })
    expect(users.error).toBe('forbidden')
  })

  it('creates, updates, resets password, and removes users', async () => {
    mockedApiFetch
      .mockResolvedValueOnce(sampleUser)
      .mockResolvedValueOnce({ items: [sampleUser], totalItems: 1, totalPages: 1, page: 1, size: 100 })
      .mockResolvedValueOnce({ ...sampleUser, status: 'DISABLED' })
      .mockResolvedValueOnce({ items: [], totalItems: 0, totalPages: 1, page: 1, size: 100 })
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce({ items: [], totalItems: 0, totalPages: 1, page: 1, size: 100 })

    const users = useUsersStore()

    const created = await users.create({
      username: 'ada',
      email: 'ada@acme.test',
      role: 'MEMBER',
      password: 'correct-horse-battery',
    })
    expect(created.id).toBe('3')
    expect(mockedApiFetch).toHaveBeenNthCalledWith(1, '/users', {
      method: 'POST',
      body: JSON.stringify({
        username: 'ada',
        email: 'ada@acme.test',
        role: 'MEMBER',
        password: 'correct-horse-battery',
      }),
    })

    const updated = await users.update('3', { status: 'DISABLED' })
    expect(updated.status).toBe('DISABLED')
    expect(mockedApiFetch).toHaveBeenNthCalledWith(3, '/users/3', {
      method: 'PATCH',
      body: JSON.stringify({ status: 'DISABLED' }),
    })

    await users.resetPassword('3', 'another-valid-password')
    expect(mockedApiFetch).toHaveBeenNthCalledWith(5, '/users/3/password', {
      method: 'POST',
      body: JSON.stringify({ password: 'another-valid-password' }),
    })

    await users.remove('3')
    expect(mockedApiFetch).toHaveBeenNthCalledWith(6, '/users/3', {
      method: 'DELETE',
    })
  })
})

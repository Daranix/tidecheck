// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { useAuthStore } from '@/stores/auth'
import { mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import UsersView from '@/views/UsersView.vue'

describe('UsersView', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('mounts UsersView with rows and hides self-destructive actions on current admin row', async () => {
    const i18n = createTestI18n('en')
    const auth = useAuthStore()
    auth.username = 'admin'
    auth.role = 'ADMIN'
    auth.initialized = true

    mockedApiFetch.mockResolvedValue({
      items: [
        {
          id: '1',
          username: 'admin',
          email: 'admin@acme.test',
          role: 'ADMIN',
          status: 'ACTIVE',
          hasPassword: true,
          authSources: ['LOCAL'],
          lastLoginAt: '2026-11-22T09:00:00Z',
          createdAt: '2026-11-20T08:00:00Z',
          updatedAt: '2026-11-22T09:00:00Z',
        },
        {
          id: '2',
          username: 'ada',
          email: 'ada@acme.test',
          role: 'MEMBER',
          status: 'ACTIVE',
          hasPassword: false,
          authSources: ['OIDC'],
          lastLoginAt: null,
          createdAt: '2026-11-21T08:00:00Z',
          updatedAt: '2026-11-21T08:00:00Z',
        },
      ],
      totalItems: 2,
      totalPages: 1,
      page: 1,
      size: 100,
    })

    const wrapper = mount(UsersView, {
      global: { plugins: [i18n] },
    })
    await flushPromises()

    const rows = wrapper.findAll('tbody tr')
    expect(rows).toHaveLength(2)

    const adminRow = rows[0]!
    const adaRow = rows[1]!

    expect(adminRow.text()).toContain('admin')
    expect(adminRow.text()).toContain('Current session')
    expect(adminRow.text()).not.toContain('Reset password')
    expect(adminRow.text()).not.toContain('Disable')
    expect(adminRow.find('button[aria-label="Delete"]').exists()).toBe(false)

    expect(adaRow.text()).toContain('ada')
    expect(adaRow.text()).toContain('SSO only')
    expect(adaRow.text()).toContain('Reset password')
    expect(adaRow.text()).toContain('Disable')
    expect(adaRow.find('button[aria-label="Delete"]').exists()).toBe(true)
  })

})

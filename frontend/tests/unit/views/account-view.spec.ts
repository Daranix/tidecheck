// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/api/client'
import { createTestI18n } from '../../support/i18n'
import { useAuthStore } from '@/stores/auth'
import { mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import AccountView from '@/views/AccountView.vue'

describe('AccountView', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('mounts AccountView with ChangePasswordForm when hasPassword=true, alert when false, and allows updating name and email', async () => {
    const i18n = createTestI18n('en')
    const auth = useAuthStore()
    auth.username = 'admin'
    auth.displayName = 'Admin User'
    auth.role = 'ADMIN'
    auth.authSource = 'LOCAL'
    auth.hasPassword = true
    auth.email = 'admin@acme.test'

    mockedApiFetch.mockResolvedValueOnce({
      username: 'admin',
      displayName: 'Grace Hopper',
      role: 'ADMIN',
      authSource: 'LOCAL',
      hasPassword: true,
      email: 'grace@acme.test',
    })

    const localWrapper = mount(AccountView, {
      global: { plugins: [i18n] },
    })
    await flushPromises()
    expect(localWrapper.find('#account-current-password').exists()).toBe(true)
    expect(localWrapper.text()).toContain('Admin User')
    expect(localWrapper.text()).toContain('admin@acme.test')

    const nameInput = localWrapper.get('#account-display-name')
    const emailInput = localWrapper.get('#account-email')
    await nameInput.setValue('Grace Hopper')
    await nameInput.trigger('input')
    await emailInput.setValue('grace@acme.test')
    await emailInput.trigger('input')

    const forms = localWrapper.findAll('form')
    await forms[0]!.trigger('submit')
    await vi.waitFor(() => {
      expect(mockedApiFetch).toHaveBeenCalledWith('/auth/profile', {
        method: 'PATCH',
        body: JSON.stringify({
          displayName: 'Grace Hopper',
          email: 'grace@acme.test',
        }),
      })
    })
    expect(auth.displayName).toBe('Grace Hopper')
    expect(auth.email).toBe('grace@acme.test')

    mockedApiFetch.mockRejectedValueOnce(new ApiError(409, 'email already in use'))
    await forms[0]!.trigger('submit')
    await vi.waitFor(() => {
      expect(localWrapper.text()).toContain('Email address is already in use.')
    })

    auth.authSource = 'OIDC'
    auth.hasPassword = false
    await flushPromises()
    expect(localWrapper.find('#account-current-password').exists()).toBe(false)
    expect(localWrapper.text()).toContain('managed by your identity provider')
    expect(localWrapper.find('#account-display-name').exists()).toBe(true)
  })

})

// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { makeRouter, mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import LoginView from '@/views/LoginView.vue'
import { createPinia, setActivePinia } from 'pinia'
import { ApiError } from '@/api/client'

describe('LoginView', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('mounts LoginView, displays invalid credential alert, SSO button, and error mapping', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/login?expired=1&error=not_provisioned')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/auth/config') {
        return { ssoEnabled: true, providerName: 'Company SSO' }
      }
      throw new ApiError(401, 'unauthorized')
    })

    const wrapper = mount(LoginView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.find('[data-slot="tidecheck-logo"]').exists()).toBe(true)
    expect(wrapper.text()).toContain('TIDECHECK')
    expect(wrapper.text()).toContain(
      'Your identity is not provisioned for TIDECHECK. Contact an administrator.',
    )
    const ssoAnchor = wrapper.find('a[href="/api/auth/oidc/login"]')
    expect(ssoAnchor.exists()).toBe(true)
    expect(ssoAnchor.text()).toContain('Continue with Company SSO')

    const userInput = wrapper.get('#username')
    const passInput = wrapper.get('#password')
    await userInput.setValue('admin')
    await userInput.trigger('input')
    await passInput.setValue('wrong-pass')
    await passInput.trigger('input')
    await wrapper.get('form').trigger('submit')

    await vi.waitFor(() => {
      expect(wrapper.find('[role="alert"]').text()).toContain('Invalid username or password')
    })

    // Hides SSO anchor when ssoEnabled is false and maps account_disabled / sso errors
    setActivePinia(createPinia())
    const disabledAccountRouter = makeRouter()
    await disabledAccountRouter.push('/login?error=account_disabled')
    await disabledAccountRouter.isReady()
    mockedApiFetch.mockResolvedValue({ ssoEnabled: true, providerName: 'Company SSO' })
    const accountDisabledWrapper = mount(LoginView, {
      global: { plugins: [i18n, disabledAccountRouter] },
    })
    await flushPromises()
    expect(accountDisabledWrapper.text()).toContain(
      'Your account is disabled. Contact an administrator.',
    )

    setActivePinia(createPinia())
    mockedApiFetch.mockResolvedValue({ ssoEnabled: false, providerName: 'Single sign-on' })
    await router.push('/login?error=sso')
    const disabledWrapper = mount(LoginView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()
    expect(disabledWrapper.find('a[href="/api/auth/oidc/login"]').exists()).toBe(false)
    expect(disabledWrapper.text()).toContain(
      'Single sign-on failed. Try again or sign in with local credentials.',
    )
  })

})

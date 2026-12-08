// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createTestI18n } from '../../support/i18n'
import { makeRouter, mockedApiFetch, useViewTestMocks } from '../../support/views'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return { ...actual, apiFetch: vi.fn() }
})

import AppShell from '@/layouts/AppShell.vue'
import ApiDocsView from '@/views/ApiDocsView.vue'
import { createPinia, setActivePinia } from 'pinia'
import { useAuthStore } from '@/stores/auth'

describe('AppShell', () => {
  beforeEach(useViewTestMocks)

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('renders AppShell sidebar navigation based on role and AI provider settings', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/')
    await router.isReady()

    const auth = useAuthStore()
    auth.username = 'admin'
    auth.role = 'ADMIN'
    auth.initialized = true

    mockedApiFetch.mockResolvedValue({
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
      updatedBy: null,
      updatedAt: null,
    })

    const adminWrapper = mount(AppShell, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(adminWrapper.find('[data-slot="tidecheck-logo"]').exists()).toBe(true)
    expect(adminWrapper.text()).toContain('TIDECHECK')
    expect(adminWrapper.text()).toContain('Dashboard')
    expect(adminWrapper.text()).toContain('Images')
    expect(adminWrapper.text()).toContain('Vulnerabilities')
    expect(adminWrapper.text()).toContain('Repositories')
    expect(adminWrapper.text()).toContain('Scheduled Scans')
    expect(adminWrapper.text()).toContain('Settings')
    expect(adminWrapper.text()).toContain('API Documentation')
    expect(adminWrapper.text()).toContain('Account')
    expect(adminWrapper.text()).toContain('Users')
    expect(adminWrapper.text()).not.toContain('AI Chat')

    // Member with AI enabled sees AI Chat + Settings + Account, not Users
    setActivePinia(createPinia())
    const memberAuth = useAuthStore()
    memberAuth.username = 'ada'
    memberAuth.role = 'MEMBER'
    memberAuth.initialized = true

    mockedApiFetch.mockResolvedValue({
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
      updatedBy: 'admin',
      updatedAt: '2026-11-22T10:00:00Z',
    })

    const memberWrapper = mount(AppShell, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(memberWrapper.text()).toContain('AI Chat')
    expect(memberWrapper.text()).toContain('Settings')
    expect(memberWrapper.text()).toContain('API Documentation')
    expect(memberWrapper.text()).toContain('Account')
    expect(memberWrapper.text()).not.toContain('Users')

    const apiDocsWrapper = mount(ApiDocsView, { global: { plugins: [i18n, router] } })
    await flushPromises()
    expect(apiDocsWrapper.text()).toContain('API Documentation')
    expect(apiDocsWrapper.get('iframe').attributes('src')).toBe('/q/swagger-ui/')
    expect(apiDocsWrapper.find('a[href="/q/openapi?format=json"]').exists()).toBe(true)
    expect(apiDocsWrapper.find('a[href="/q/openapi?format=yaml"]').exists()).toBe(true)
  })

})

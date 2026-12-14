// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { apiFetch } from '@/api/client'
import type { AppSettingsView } from '@/api/types'
import TriggerScanSheet from '@/components/images/TriggerScanSheet.vue'
import ScheduleFormSheet from '@/components/schedules/ScheduleFormSheet.vue'
import { useAuthStore } from '@/stores/auth'
import { normalizeAppSettings, useSettingsStore } from '@/stores/settings'
import SettingsView from '@/views/SettingsView.vue'
import { createTestI18n } from '../support/i18n'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return {
    ...actual,
    apiFetch: vi.fn(),
  }
})

const mockedApiFetch = vi.mocked(apiFetch)

async function makeSettingsRouter(path = '/settings') {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{
      path: '/settings/:tab(general|ai|api-keys|reports|appearance|about)?',
      name: 'settings',
      component: { template: '<div />' },
    }],
  })
  await router.push(path)
  await router.isReady()
  return router
}

const configuredSettings: AppSettingsView = {
  general: { defaultScanners: ['trivy'] },
  branding: {
    companyName: 'Acme Security',
    logo: '',
    footerNote: 'Confidential',
    accentColor: '#123456',
  },
  ai: {
    mode: 'openai-compatible',
    endpoint: 'https://llm.example.com/v1',
    endpointHost: 'llm.example.com',
    modelId: 'gpt-4o-mini',
    apiKeyConfigured: true,
    reasoningEffort: 'high',
    requireConfirmation: true,
  },
  capabilities: {
    aiChat: true,
    findingExplanation: true,
  },
  updatedBy: 'admin',
  updatedAt: '2026-11-22T10:00:00Z',
}

describe('useSettingsStore & SettingsView', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
    vi.stubGlobal(
      'matchMedia',
      vi.fn().mockImplementation(() => ({
        matches: false,
        media: '(prefers-color-scheme: dark)',
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
      })),
    )
  })

  it('fails closed before loading and deduplicates ensureLoaded calls', async () => {
    const settings = useSettingsStore()
    expect(settings.loaded).toBe(false)
    expect(settings.aiChatAvailable).toBe(false)
    expect(settings.findingExplanationAvailable).toBe(false)
    expect(settings.defaultScanners).toEqual(['trivy', 'grype'])

    mockedApiFetch.mockResolvedValue(configuredSettings)

    await Promise.all([settings.ensureLoaded(), settings.ensureLoaded()])
    await settings.ensureLoaded()

    expect(mockedApiFetch).toHaveBeenCalledTimes(1)
    expect(mockedApiFetch).toHaveBeenCalledWith('/settings', {
      signal: expect.any(AbortSignal),
    })
    expect(settings.loaded).toBe(true)
    expect(settings.aiChatAvailable).toBe(true)
    expect(settings.findingExplanationAvailable).toBe(true)
    expect(settings.defaultScanners).toEqual(['trivy'])

    settings.clear()
    expect(settings.loaded).toBe(false)
    expect(settings.aiChatAvailable).toBe(false)
  })

  it('mutates general, AI settings, and runs provider test', async () => {
    mockedApiFetch
      .mockResolvedValueOnce({
        ...configuredSettings,
        general: { defaultScanners: ['trivy', 'syft'] },
      })
      .mockResolvedValueOnce({ ok: true, latencyMs: 84 })
      .mockResolvedValueOnce({
        ...configuredSettings,
        ai: {
          ...configuredSettings.ai,
          mode: 'none',
          endpoint: '',
          endpointHost: null,
          modelId: '',
          apiKeyConfigured: false,
        },
        capabilities: { aiChat: false, findingExplanation: false },
      })

    const auth = useAuthStore()
    auth.role = 'ADMIN'
    auth.username = 'admin'

    const settings = useSettingsStore()
    expect(settings.isAdmin).toBe(true)

    await settings.updateGeneral(['trivy', 'syft'])
    expect(mockedApiFetch).toHaveBeenNthCalledWith(1, '/settings/general', {
      method: 'PUT',
      body: JSON.stringify({ defaultScanners: ['trivy', 'syft'] }),
    })
    expect(settings.defaultScanners).toEqual(['trivy', 'syft'])

    const testRes = await settings.testProvider({ mode: 'openai-compatible' })
    expect(testRes).toEqual({ ok: true, latencyMs: 84 })
    expect(mockedApiFetch).toHaveBeenNthCalledWith(2, '/settings/ai/test', {
      method: 'POST',
      body: JSON.stringify({ mode: 'openai-compatible' }),
    })

    await settings.updateAi({
      mode: 'none',
      endpoint: '',
      modelId: '',
      reasoningEffort: 'medium',
      requireConfirmation: false,
    })
    expect(settings.data.ai.mode).toBe('none')
    expect(settings.aiChatAvailable).toBe(false)
  })

  it('updates branding settings and normalizes the response', async () => {
    mockedApiFetch.mockResolvedValueOnce({
      ...configuredSettings,
      branding: {
        companyName: 'Acme',
        logo: 'data:image/png;base64,AA==',
        footerNote: 'Internal',
        accentColor: '#abcdef',
      },
    })

    const settings = useSettingsStore()
    const updated = await settings.updateBranding({
      companyName: 'Acme',
      footerNote: 'Internal',
      accentColor: '#abcdef',
    })

    expect(mockedApiFetch).toHaveBeenCalledWith('/settings/branding', {
      method: 'PUT',
      body: JSON.stringify({ companyName: 'Acme', footerNote: 'Internal', accentColor: '#abcdef' }),
    })
    expect(updated.branding.accentColor).toBe('#abcdef')
    expect(settings.data.branding.logo).toBe('data:image/png;base64,AA==')
  })

  it('falls back to the default branding when the payload is invalid', () => {
    const normalized = normalizeAppSettings({
      branding: { accentColor: 'red', companyName: 42 },
    })

    expect(normalized.branding.accentColor).toBe('#0f766e')
    expect(normalized.branding.companyName).toBe('')
  })

  it('renders editable settings for ADMIN and runs test connection inline', async () => {
    const i18n = createTestI18n('en')
    const router = await makeSettingsRouter()
    const auth = useAuthStore()
    auth.username = 'admin'
    auth.role = 'ADMIN'
    auth.initialized = true

    mockedApiFetch.mockImplementation(async (path: string, init?: RequestInit) => {
      if (path === '/settings') return configuredSettings
      if (path === '/settings/ai/test') return { ok: true, latencyMs: 120 }
      if (path === '/api-keys' && (!init || !init.method)) return []
      if (path === '/api-keys' && init?.method === 'POST') {
        return {
          id: '99',
          name: 'Cursor MCP',
          keyPrefix: 'tc_a1b2c3d4',
          secretKey: 'tc_a1b2c3d4_secretvalue123456',
          createdBy: 'admin',
          createdAt: '2026-11-22T12:00:00Z',
          expiresAt: null,
        }
      }
      return configuredSettings
    })

    const wrapper = mount(SettingsView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('General')
    expect(wrapper.text()).toContain('AI Provider')
    expect(wrapper.text()).toContain('Admin API Keys & MCP Access')
    expect(wrapper.text()).toContain('Appearance')
    expect(wrapper.text()).toContain('About')
    expect(wrapper.findAll('[role="tab"]')).toHaveLength(4)
    expect(wrapper.text()).toContain('Key configured')
    expect(wrapper.text()).not.toContain('Only administrators can modify General, Reports and AI Provider settings.')

    const apiKeysTab = wrapper.findAll('[role="tab"]').find((tab) => tab.text() === 'API keys')
    expect(apiKeysTab).toBeTruthy()
    await apiKeysTab!.trigger('click')

    await wrapper.get('#api-key-name').setValue('Cursor MCP')
    const createKeyBtn = wrapper
      .findAll('button[type="submit"]')
      .find((btn) => btn.text().includes('Create API key'))
    expect(createKeyBtn).toBeTruthy()
    await createKeyBtn!.trigger('click')
    await wrapper.findAll('form').find((f) => f.find('#api-key-name').exists())!.trigger('submit')
    await flushPromises()

    expect(wrapper.text()).toContain('tc_a1b2c3d4_secretvalue123456')
    expect(wrapper.text()).toContain('/api/mcp')

    const aiTab = wrapper.findAll('[role="tab"]').find((tab) => tab.text() === 'AI')
    expect(aiTab).toBeTruthy()
    await aiTab!.trigger('click')

    const endpointInput = wrapper.get<HTMLInputElement>('#settings-ai-endpoint')
    await endpointInput.setValue('https://draft.example.com/v1')
    const generalTab = wrapper.findAll('[role="tab"]').find((tab) => tab.text() === 'General')
    expect(generalTab).toBeTruthy()
    await generalTab!.trigger('click')
    await aiTab!.trigger('click')
    expect(wrapper.get<HTMLInputElement>('#settings-ai-endpoint').element.value)
      .toBe('https://draft.example.com/v1')

    const testBtn = wrapper
      .findAll('button')
      .find((btn) => btn.text().includes('Test connection'))
    expect(testBtn).toBeTruthy()
    expect((testBtn!.element as HTMLButtonElement).disabled).toBe(false)

    await testBtn!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('Connection succeeded (120 ms)')
  })

  it('renders read-only disabled controls with admin hint for MEMBER', async () => {
    const i18n = createTestI18n('en')
    const router = await makeSettingsRouter()
    const auth = useAuthStore()
    auth.username = 'ada'
    auth.role = 'MEMBER'
    auth.initialized = true

    mockedApiFetch.mockResolvedValue(configuredSettings)

    const wrapper = mount(SettingsView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain(
      'Only administrators can modify General, Reports and AI Provider settings.',
    )
    expect(wrapper.find('#api-key-name').exists()).toBe(true)

    const saveButtons = wrapper
      .findAll('button[type="submit"]')
    expect(saveButtons.length).toBeGreaterThanOrEqual(2)
    for (const btn of saveButtons) {
      expect((btn.element as HTMLButtonElement).disabled).toBe(true)
    }

    const endpointInput = wrapper.find<HTMLInputElement>('#settings-ai-endpoint')
    expect(endpointInput.exists()).toBe(true)
    expect(endpointInput.element.disabled).toBe(true)
  })

  it('drives the active Settings tab from the route and restores it with history navigation', async () => {
    const i18n = createTestI18n('en')
    const router = await makeSettingsRouter('/settings/api-keys?source=unit')
    mockedApiFetch.mockResolvedValue(configuredSettings)

    const wrapper = mount(SettingsView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const activeTab = () => wrapper.get('[role="tab"][aria-selected="true"]').text()
    expect(activeTab()).toBe('API keys')

    await router.push('/settings/ai?source=unit')
    await flushPromises()

    expect(router.currentRoute.value.fullPath).toBe('/settings/ai?source=unit')
    expect(activeTab()).toBe('AI')

    router.back()
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/settings/api-keys?source=unit')
    expect(activeTab()).toBe('API keys')

    router.forward()
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/settings/ai?source=unit')
    expect(activeTab()).toBe('AI')

    await router.replace('/settings/about?source=unit')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/settings/general?source=unit')
    expect(activeTab()).toBe('General')
  })

  it('initializes TriggerScanSheet and ScheduleFormSheet scanners from settings.defaultScanners', async () => {
    const i18n = createTestI18n('en')
    const settings = useSettingsStore()
    settings.data = {
      ...settings.data,
      general: { defaultScanners: ['trivy', 'dockle'] },
    }

    mount(TriggerScanSheet, {
      props: {
        open: true,
        image: { id: '1', reference: 'alpine:3.20', architecture: 'amd64' },
      },
      global: { plugins: [i18n] },
    })
    await flushPromises()

    const trivyBox = document.body.querySelector<HTMLElement>('#scan-scanner-trivy')
    const grypeBox = document.body.querySelector<HTMLElement>('#scan-scanner-grype')
    const dockleBox = document.body.querySelector<HTMLElement>('#scan-scanner-dockle')
    expect(trivyBox?.getAttribute('data-state')).toBe('checked')
    expect(grypeBox?.getAttribute('data-state')).toBe('unchecked')
    expect(dockleBox?.getAttribute('data-state')).toBe('checked')

    mount(ScheduleFormSheet, {
      props: { open: true, schedule: null },
      global: { plugins: [i18n] },
    })
    await flushPromises()

    const schedTrivy = document.body.querySelector<HTMLElement>('#schedule-scanner-trivy')
    const schedGrype = document.body.querySelector<HTMLElement>('#schedule-scanner-grype')
    const schedDockle = document.body.querySelector<HTMLElement>('#schedule-scanner-dockle')
    expect(schedTrivy?.getAttribute('data-state')).toBe('checked')
    expect(schedGrype?.getAttribute('data-state')).toBe('unchecked')
    expect(schedDockle?.getAttribute('data-state')).toBe('checked')
  })

  it('fills SubQ Savant endpoint and modelId with one click from the AI preset', async () => {
    const i18n = createTestI18n('en')
    const router = await makeSettingsRouter('/settings/ai')
    const auth = useAuthStore()
    auth.username = 'admin'
    auth.role = 'ADMIN'
    auth.initialized = true

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/settings') {
        return {
          ...configuredSettings,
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
      return configuredSettings
    })

    const wrapper = mount(SettingsView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.find('#settings-ai-endpoint').exists()).toBe(false)

    await wrapper.get('[data-testid="preset-subq-savant"]').trigger('click')
    await flushPromises()

    expect(wrapper.get<HTMLInputElement>('#settings-ai-endpoint').element.value).toBe('https://api.subq.ai/v1')
    expect(wrapper.get<HTMLInputElement>('#settings-ai-model').element.value).toBe('subq-savant-latest')
  })
})

// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { apiFetch } from '@/api/client'
import type { ImageView, JobView, ScheduleView } from '@/api/types'
import {
  AiChainOfThought,
  AiChat,
  AiCheckpoint,
  AiConfirmation,
  AiContext,
  AiFileTree,
  AiInlineCitation,
  AiMessage,
  AiModelSelector,
  AiPlan,
  AiPromptInput,
  AiQueue,
  AiReasoning,
  AiSources,
  AiStackTrace,
  AiSubagent,
  AiSuggestion,
  AiTask,
  AiTerminal,
  AiTestResults,
  AiTool,
} from '@/components/ai-elements'
import AppShell from '@/layouts/AppShell.vue'
import {
  extractImageReferencesFromText,
  parseCronFromNaturalLanguage,
  parseNaturalLanguageIntent,
  parseScannersFromText,
} from '@/lib/ai/naturalLanguageParser'
import { useAiChatStore } from '@/stores/aiChat'
import AiChatView from '@/views/AiChatView.vue'
import { createTestI18n } from '../support/i18n'

vi.mock('@/api/client', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/client')>()
  return {
    ...actual,
    apiFetch: vi.fn(),
  }
})

const mockedApiFetch = vi.mocked(apiFetch)

const sampleImages: ImageView[] = [
  {
    id: 1,
    reference: 'alpine:3.20',
    digest: 'sha256:abc123',
    sourceType: 'REGISTRY',
    architecture: 'amd64',
    sizeBytes: 3_500_000,
    status: 'ACTIVE',
    createdAt: '2026-11-18T10:00:00Z',
  },
  {
    id: 2,
    reference: 'nginx:latest',
    digest: 'sha256:def456',
    sourceType: 'REGISTRY',
    architecture: 'amd64',
    sizeBytes: 54_000_000,
    status: 'ACTIVE',
    createdAt: '2026-11-18T11:00:00Z',
  },
]

const sampleSchedules: ScheduleView[] = [
  {
    id: 10,
    name: 'nightly-alpine',
    imageId: 1,
    cron: '0 3 * * *',
    scanners: ['trivy', 'grype'],
    enabled: true,
    nextRunAt: '2026-11-21T03:00:00Z',
    lastRunAt: null,
  },
]

function makeRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', name: 'dashboard', component: { template: '<div />' } },
      { path: '/images', name: 'images', component: { template: '<div />' } },
      { path: '/images/:id', name: 'image-detail', component: { template: '<div />' } },
      { path: '/vulnerabilities', name: 'vulnerabilities', component: { template: '<div />' } },
      { path: '/repositories', name: 'repositories', component: { template: '<div />' } },
      { path: '/scheduled-scans', name: 'scheduled-scans', component: { template: '<div />' } },
      { path: '/ai-chat', name: 'ai-chat', component: AiChatView },
    ],
  })
}

describe('Natural Language Parser', () => {
  it('extracts scanners including wildcard keywords', () => {
    expect(parseScannersFromText('Scan nginx:latest with trivy and syft')).toEqual(['trivy', 'syft'])
    expect(parseScannersFromText('Run all scanners on alpine:3.20')).toEqual([
      'trivy',
      'grype',
      'syft',
      'dockle',
    ])
    expect(parseScannersFromText('Escanea con todos los escáneres')).toEqual([
      'trivy',
      'grype',
      'syft',
      'dockle',
    ])
    expect(parseScannersFromText('Scan nginx:latest')).toEqual(['trivy', 'grype'])
  })

  it('parses natural-language schedules into 5-field UTC cron expressions', () => {
    expect(parseCronFromNaturalLanguage('Schedule daily at 03:00')?.cron).toBe('0 3 * * *')
    expect(parseCronFromNaturalLanguage('Programar cada día a las 04:15')?.cron).toBe('15 4 * * *')
    expect(parseCronFromNaturalLanguage('Run every 6 hours')?.cron).toBe('0 */6 * * *')
    expect(parseCronFromNaturalLanguage('Run every 15 minutes')?.cron).toBe('*/15 * * * *')
    expect(parseCronFromNaturalLanguage('Weekly every Monday at 02:30')?.cron).toBe('30 2 * * 1')
    expect(parseCronFromNaturalLanguage('Use cron 10 5 * * 5')?.cron).toBe('10 5 * * 5')
  })

  it('extracts image references while ignoring clock times and URLs', () => {
    const refs = extractImageReferencesFromText(
      'Scan ghcr.io/acme/api:1.2.3 and nginx:latest daily at 03:00 from https://ghcr.io',
    )
    expect(refs).toEqual(['ghcr.io/acme/api:1.2.3', 'nginx:latest'])
  })

  it('classifies scan and schedule intents accurately', () => {
    const scanIntent = parseNaturalLanguageIntent(
      'Scan all tracked images with trivy and dockle',
      sampleImages,
      sampleSchedules,
    )
    expect(scanIntent.kind).toBe('scan')
    if (scanIntent.kind === 'scan') {
      expect(scanIntent.scanAll).toBe(true)
      expect(scanIntent.targetImages).toHaveLength(2)
      expect(scanIntent.scanners).toEqual(['trivy', 'dockle'])
    }

    const schedIntent = parseNaturalLanguageIntent(
      'Schedule a weekly scan for nginx:latest every Monday at 02:00 with grype',
      sampleImages,
      sampleSchedules,
    )
    expect(schedIntent.kind).toBe('schedule_create')
    if (schedIntent.kind === 'schedule_create') {
      expect(schedIntent.cron).toBe('0 2 * * 1')
      expect(schedIntent.targetImages.map((i) => i.id)).toEqual([2])
      expect(schedIntent.scanners).toEqual(['grype'])
    }
  })
})

describe('AI Elements & AI Chat Integration', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
    window.localStorage.clear()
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

  it('exports all 21 required shadcn-vue AI Elements components', () => {
    const components = [
      AiChainOfThought,
      AiChat,
      AiCheckpoint,
      AiConfirmation,
      AiContext,
      AiFileTree,
      AiInlineCitation,
      AiMessage,
      AiModelSelector,
      AiPlan,
      AiPromptInput,
      AiQueue,
      AiReasoning,
      AiSources,
      AiStackTrace,
      AiSubagent,
      AiSuggestion,
      AiTask,
      AiTerminal,
      AiTestResults,
      AiTool,
    ]
    for (const comp of components) {
      expect(comp).toBeTruthy()
    }
  })

  it('renders AI Chat link in the left sidebar navigation', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    mockedApiFetch.mockResolvedValue([])

    const wrapper = mount(AppShell, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const aiLink = wrapper.find('a[href="/ai-chat"]')
    expect(aiLink.exists()).toBe(true)
    expect(aiLink.text()).toBe('AI Chat')
    expect(aiLink.attributes('aria-current')).toBe('page')
  })

  it('configures LLM endpoint and optional API key and persists config', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    mockedApiFetch.mockResolvedValue([])

    const wrapper = mount(AiChatView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const configButton = wrapper
      .findAll('button')
      .find((btn) => btn.text().includes('Endpoint'))
    expect(configButton).toBeTruthy()
    await configButton!.trigger('click')
    await flushPromises()

    const endpointInput = document.body.querySelector<HTMLInputElement>('#ai-endpoint-url')!
    const apiKeyInput = document.body.querySelector<HTMLInputElement>('#ai-api-key')!
    const modelInput = document.body.querySelector<HTMLInputElement>('#ai-model-id')!
    expect(endpointInput).toBeTruthy()

    endpointInput.value = 'https://llm.example.com/v1'
    endpointInput.dispatchEvent(new Event('input', { bubbles: true }))
    apiKeyInput.value = ''
    apiKeyInput.dispatchEvent(new Event('input', { bubbles: true }))
    modelInput.value = 'gpt-4o-mini'
    modelInput.dispatchEvent(new Event('input', { bubbles: true }))
    await flushPromises()

    const form = document.body.querySelector('form')!
    form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
    await flushPromises()

    const store = useAiChatStore()
    await vi.waitFor(() => {
      expect(store.config.endpoint).toBe('https://llm.example.com/v1')
      expect(store.config.apiKey).toBe('')
      expect(store.config.modelId).toBe('gpt-4o-mini')
    })
    expect(wrapper.text()).toContain('Endpoint: llm.example.com')
  })

  it('scans an image and creates a schedule from natural language via AI SDK', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    const queuedJob: JobView = {
      id: 101,
      imageId: 1,
      imageReference: 'alpine:3.20',
      scheduleId: null,
      status: 'COMPLETED',
      scanners: ['trivy', 'syft'],
      triggeredBy: 'admin',
      errorMessage: null,
      createdAt: '2026-11-20T01:00:00Z',
      startedAt: '2026-11-20T01:00:01Z',
      finishedAt: '2026-11-20T01:00:04Z',
    }

    mockedApiFetch.mockImplementation(async (path: string, init?: RequestInit) => {
      if (path === '/images') return sampleImages
      if (path === '/schedules' && (!init || !init.method)) return sampleSchedules
      if (path === '/scans' && init?.method === 'POST') return queuedJob
      if (path.startsWith('/scans/101/logs')) {
        return {
          jobId: 101,
          status: 'COMPLETED',
          offset: 0,
          content: '[trivy] scan finished with 0 critical findings\n[syft] SBOM generated',
          finished: true,
        }
      }
      if (path === '/scans/overview') return []
      if (path === '/schedules' && init?.method === 'POST') {
        return {
          id: 11,
          name: 'alpine-3-20-daily',
          imageId: 1,
          cron: '0 3 * * *',
          scanners: ['trivy', 'grype'],
          enabled: true,
          nextRunAt: '2026-11-21T03:00:00Z',
          lastRunAt: null,
        }
      }
      return []
    })

    const wrapper = mount(AiChatView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const textarea = wrapper.get('#ai-chat-prompt-textarea')
    await textarea.setValue('Scan alpine:3.20 with trivy and syft')
    await wrapper.get('[data-slot="ai-prompt-input"]').trigger('submit')

    await vi.waitFor(() => {
      expect(mockedApiFetch).toHaveBeenCalledWith('/scans', {
        method: 'POST',
        body: JSON.stringify({ imageId: 1, scanners: ['trivy', 'syft'] }),
      })
      expect(wrapper.text()).toContain('Scan #101')
      expect(wrapper.text()).toContain('[trivy] scan finished')
    })

    // Check rendered AI Elements on the scan turn
    expect(wrapper.find('[data-slot="ai-message"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-reasoning"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-chain-of-thought"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-plan"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-subagent"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-task"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-tool"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-queue"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-terminal"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-test-results"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-file-tree"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-inline-citation"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-sources"]').exists()).toBe(true)
    expect(wrapper.find('[data-slot="ai-checkpoint"]').exists()).toBe(true)

    // Second turn: schedule creation in natural language
    await textarea.setValue('Schedule a daily scan for alpine:3.20 at 03:00 with trivy and grype')
    await wrapper.get('[data-slot="ai-prompt-input"]').trigger('submit')

    await vi.waitFor(() => {
      expect(mockedApiFetch).toHaveBeenCalledWith('/schedules', {
        method: 'POST',
        body: JSON.stringify({
          name: 'alpine-3-20-daily',
          imageId: 1,
          cron: '0 3 * * *',
          scanners: ['trivy', 'grype'],
          enabled: true,
        }),
      })
    })

    // Verify checkpoint restore rewinds conversation back to the first assistant turn
    await vi.waitFor(() => {
      const restoreBtns = wrapper
        .findAll('button')
        .filter((btn) => btn.text().includes('Restore checkpoint'))
      expect(restoreBtns.length).toBeGreaterThan(0)
    })
    const restoreBtn = wrapper
      .findAll('button')
      .find((btn) => btn.text().includes('Restore checkpoint'))!
    await restoreBtn.trigger('click')
    await flushPromises()
    expect(useAiChatStore().messages).toHaveLength(2)
  })

  it('requests confirmation before executing when requireConfirmation is enabled and supports checkpoints', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string, init?: RequestInit) => {
      if (path === '/images') return sampleImages
      if (path === '/schedules' && (!init || !init.method)) return sampleSchedules
      if (path === '/scans' && init?.method === 'POST') {
        return {
          id: 202,
          imageId: 2,
          imageReference: 'nginx:latest',
          scheduleId: null,
          status: 'QUEUED',
          scanners: ['trivy'],
          triggeredBy: 'admin',
          errorMessage: null,
          createdAt: '2026-11-20T01:05:00Z',
          startedAt: null,
          finishedAt: null,
        }
      }
      if (path.startsWith('/scans/202/logs')) {
        return { jobId: 202, status: 'QUEUED', offset: 0, content: '', finished: false }
      }
      return []
    })

    const store = useAiChatStore()
    store.persistConfig({
      ...store.config,
      requireConfirmation: true,
    })

    const wrapper = mount(AiChatView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const textarea = wrapper.get('#ai-chat-prompt-textarea')
    await textarea.setValue('Scan nginx:latest with trivy')
    await wrapper.get('[data-slot="ai-prompt-input"]').trigger('submit')

    await vi.waitFor(() => {
      expect(wrapper.find('[data-slot="ai-confirmation"]').exists()).toBe(true)
    })
    // Scan must not have executed yet before approval
    expect(mockedApiFetch).not.toHaveBeenCalledWith('/scans', expect.anything())

    const approveBtn = wrapper
      .findAll('button')
      .find((btn) => btn.text().includes('Approve & execute'))
    expect(approveBtn).toBeTruthy()
    await approveBtn!.trigger('click')

    await vi.waitFor(() => {
      expect(mockedApiFetch).toHaveBeenCalledWith('/scans', {
        method: 'POST',
        body: JSON.stringify({ imageId: 2, scanners: ['trivy'] }),
      })
    })
  })

  it('renders AiStackTrace component for execution errors', () => {
    const i18n = createTestI18n('en')
    const wrapper = mount(AiStackTrace, {
      props: {
        stackTrace: {
          id: 'err-1',
          title: 'EndpointConnectionError',
          message: 'Failed to reach http://localhost:11434/v1',
          frames: ['at createOpenAICompatible (index.js:12)', 'at sendMessages (agentTransport.ts:390)'],
        },
      },
      global: { plugins: [i18n] },
    })

    expect(wrapper.text()).toContain('EndpointConnectionError')
    expect(wrapper.text()).toContain('Failed to reach http://localhost:11434/v1')
    expect(wrapper.text()).toContain('agentTransport.ts:390')
  })
})

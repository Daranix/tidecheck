// @vitest-environment jsdom
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { apiFetch } from '@/api/client'
import type { AppSettingsView, ImageView, JobView, ScheduleView } from '@/api/types'
import {
  AiChainOfThought,
  AiChat,
  AiCheckpoint,
  AiConfirmation,
  AiContext,
  AiFileTree,
  AiInlineCitation,
  AiMarkdown,
  AiMessage,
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
import { createLocalTidecheckModel } from '@/lib/ai/localLanguageModel'
import { resetMcpClient } from '@/lib/ai/mcpClient'
import {
  extractImageReferencesFromText,
  parseCronFromNaturalLanguage,
  parseNaturalLanguageIntent,
  parseScannersFromText,
} from '@/lib/ai/naturalLanguageParser'
import { useAiChatStore } from '@/stores/aiChat'
import { useImagesStore } from '@/stores/images'
import { useSchedulesStore } from '@/stores/schedules'
import { useSettingsStore } from '@/stores/settings'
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

const configuredAiSettings: AppSettingsView = {
  general: { defaultScanners: ['trivy', 'grype'] },
  branding: { companyName: '', logo: '', footerNote: '', accentColor: '#0f766e' },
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
}

const sampleImages: ImageView[] = [
  {
    id: '1',
    reference: 'alpine:3.20',
    digest: 'sha256:abc123',
    sourceType: 'REGISTRY',
    architecture: 'amd64',
    sizeBytes: 3_500_000,
    status: 'ACTIVE',
    createdAt: '2026-11-18T10:00:00Z',
  },
  {
    id: '2',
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
    id: '10',
    name: 'nightly-alpine',
    imageId: '1',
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
      { path: '/registries', name: 'registries', component: { template: '<div />' } },
      { path: '/code-repositories', name: 'code-repositories', component: { template: '<div />' } },
      { path: '/scheduled-scans', name: 'scheduled-scans', component: { template: '<div />' } },
      { path: '/ai-chat', name: 'ai-chat', component: AiChatView },
      { path: '/settings', name: 'settings', component: { template: '<div />' } },
      { path: '/api-docs', name: 'api-docs', component: { template: '<div />' } },
      { path: '/account', name: 'account', component: { template: '<div />' } },
      { path: '/users', name: 'users', component: { template: '<div />' } },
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
      expect(schedIntent.targetImages.map((i) => i.id)).toEqual(['2'])
      expect(schedIntent.scanners).toEqual(['grype'])
    }
  })
})

describe('AI Elements & AI Chat Integration', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    resetMcpClient()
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

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('exports all 20 active shadcn-vue AI Elements components', () => {
    const components = [
      AiChainOfThought,
      AiChat,
      AiCheckpoint,
      AiConfirmation,
      AiContext,
      AiFileTree,
      AiInlineCitation,
      AiMessage,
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

  it('renders AI Chat link in the left sidebar navigation only when settings enable it', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/settings') {
        return {
          ...configuredAiSettings,
          ai: { ...configuredAiSettings.ai, mode: 'none' },
          capabilities: { aiChat: false, findingExplanation: false },
        }
      }
      return []
    })

    const hiddenWrapper = mount(AppShell, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()
    expect(hiddenWrapper.find('a[href="/ai-chat"]').exists()).toBe(false)

    setActivePinia(createPinia())
    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/settings') return configuredAiSettings
      return []
    })

    const shownWrapper = mount(AppShell, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const aiLink = shownWrapper.find('a[href="/ai-chat"]')
    expect(aiLink.exists()).toBe(true)
    expect(aiLink.text()).toBe('AI Chat')
    expect(aiLink.attributes('aria-current')).toBe('page')
  })

  it('renders provider-not-configured empty state instead of composer when mode=none', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/settings') {
        return {
          ...configuredAiSettings,
          ai: { ...configuredAiSettings.ai, mode: 'none' },
          capabilities: { aiChat: false, findingExplanation: false },
        }
      }
      return []
    })

    const wrapper = mount(AiChatView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('AI provider is not configured')
    expect(wrapper.find('#ai-chat-prompt-textarea').exists()).toBe(false)
    expect(wrapper.find('a[href="/settings"]').exists()).toBe(true)
  })

  it('displays admin-pinned endpoint host and model from settings and posts openai-compatible calls to /api/ai proxy', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/settings') {
        return {
          general: { defaultScanners: ['trivy', 'grype'] },
          ai: {
            mode: 'openai-compatible',
            endpoint: 'https://llm.example.com/v1',
            endpointHost: 'llm.example.com',
            modelId: 'gpt-4o-mini',
            apiKeyConfigured: true,
            reasoningEffort: 'medium',
            requireConfirmation: false,
          },
          capabilities: { aiChat: true, findingExplanation: true },
          updatedBy: 'admin',
          updatedAt: '2026-11-22T10:00:00Z',
        }
      }
      return []
    })

    const fetchSpy = vi.fn().mockResolvedValue(
      new Response(
        'data: {"id":"chat-1","object":"chat.completion.chunk","created":1,"model":"gpt-4o-mini","choices":[{"index":0,"delta":{"role":"assistant","content":"Proxy OK"},"finish_reason":null}]}\n\n'
        + 'data: {"id":"chat-1","object":"chat.completion.chunk","created":1,"model":"gpt-4o-mini","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}\n\n'
        + 'data: [DONE]\n\n',
        { status: 200, headers: { 'Content-Type': 'text/event-stream' } },
      ),
    )
    vi.stubGlobal('fetch', fetchSpy)

    const wrapper = mount(AiChatView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    expect(wrapper.text()).toContain('Endpoint: llm.example.com')
    expect(wrapper.text()).toContain('gpt-4o-mini')
    expect(wrapper.text()).not.toContain('Configure endpoint')

    const textarea = wrapper.get('#ai-chat-prompt-textarea')
    await textarea.setValue('Hello assistant')
    await wrapper.get('[data-slot="ai-prompt-input"]').trigger('submit')

    await vi.waitFor(() => {
      expect(fetchSpy).toHaveBeenCalled()
    })
    const [requestUrl, requestInit] = fetchSpy.mock.calls[0]!
    expect(String(requestUrl)).toBe('/api/ai/chat/completions')
    const headers = new Headers(requestInit?.headers)
    expect(headers.get('authorization')).toBeNull()
    expect(headers.get('accept')).toBe('text/event-stream')
    expect(requestInit?.credentials).toBe('include')
  })

  it('scans an image and creates a schedule from natural language via AI SDK', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    const queuedJob: JobView = {
      id: '101',
      imageId: '1',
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
      if (path === '/settings') return configuredAiSettings
      if (path === '/images') return sampleImages
      if (path === '/schedules' && (!init || !init.method)) return sampleSchedules
      if (path === '/scans' && init?.method === 'POST') return queuedJob
      if (path.startsWith('/scans/101/logs')) {
        return {
          jobId: '101',
          status: 'COMPLETED',
          offset: 0,
          content: '[trivy] scan finished with 0 critical findings\n[syft] SBOM generated',
          finished: true,
        }
      }
      if (path === '/scans/overview') return []
      if (path === '/schedules' && init?.method === 'POST') {
        return {
          id: '11',
          name: 'alpine-3-20-daily',
          imageId: '1',
          cron: '0 3 * * *',
          scanners: ['trivy', 'grype'],
          enabled: true,
          nextRunAt: '2026-11-21T03:00:00Z',
          lastRunAt: null,
        }
      }
      return []
    })

    const aiChat = useAiChatStore()
    const imagesStore = useImagesStore()
    const schedulesStore = useSchedulesStore()
    aiChat.setLanguageModelOverride(
      createLocalTidecheckModel({
        getImages: () => imagesStore.items,
        getSchedules: () => schedulesStore.items,
        getAttachedImageIds: () => aiChat.attachedImages.map((item) => item.id),
      }),
    )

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
        body: JSON.stringify({ imageId: '1', scanners: ['trivy', 'syft'] }),
      })
      expect(wrapper.text()).toContain('Scan #101')
      expect(wrapper.text()).toContain('[trivy] scan finished')
    })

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
    expect(wrapper.find('[data-slot="ai-inline-citation"]').exists()).toBe(false)
    expect(wrapper.find('[data-slot="ai-sources"]').exists()).toBe(true)
    await vi.waitFor(() => {
      expect(wrapper.find('[data-slot="ai-checkpoint"]').exists()).toBe(true)
    })

    await textarea.setValue('Schedule a daily scan for alpine:3.20 at 03:00 with trivy and grype')
    await wrapper.get('[data-slot="ai-prompt-input"]').trigger('submit')

    await vi.waitFor(() => {
      expect(mockedApiFetch).toHaveBeenCalledWith('/schedules', {
        method: 'POST',
        body: JSON.stringify({
          name: 'alpine-3-20-daily',
          imageId: '1',
          cron: '0 3 * * *',
          scanners: ['trivy', 'grype'],
          enabled: true,
        }),
      })
    })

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
      if (path === '/settings') {
        return {
          ...configuredAiSettings,
          ai: { ...configuredAiSettings.ai, requireConfirmation: true },
        }
      }
      if (path === '/images') return sampleImages
      if (path === '/schedules' && (!init || !init.method)) return sampleSchedules
      if (path === '/scans' && init?.method === 'POST') {
        return {
          id: '202',
          imageId: '2',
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
        return { jobId: '202', status: 'QUEUED', offset: 0, content: '', finished: false }
      }
      return []
    })

    const settings = useSettingsStore()
    await settings.ensureLoaded()
    const aiChat = useAiChatStore()
    const imagesStore = useImagesStore()
    const schedulesStore = useSchedulesStore()
    aiChat.setLanguageModelOverride(
      createLocalTidecheckModel({
        getImages: () => imagesStore.items,
        getSchedules: () => schedulesStore.items,
        getAttachedImageIds: () => aiChat.attachedImages.map((item) => item.id),
      }),
    )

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
    expect(mockedApiFetch).not.toHaveBeenCalledWith('/scans', expect.anything())

    const approveBtn = wrapper
      .findAll('button')
      .find((btn) => btn.text().includes('Approve & execute'))
    expect(approveBtn).toBeTruthy()
    await approveBtn!.trigger('click')

    await vi.waitFor(() => {
      expect(mockedApiFetch).toHaveBeenCalledWith('/scans', {
        method: 'POST',
        body: JSON.stringify({ imageId: '2', scanners: ['trivy'] }),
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

  it('parses Markdown blocks and inline formatting safely in AiMarkdown and AiMessage', () => {
    const i18n = createTestI18n('en')
    const markdown = [
      '## Scan Summary',
      '',
      'Found **2 critical** issues in `openssl@3.0.1` (*urgent* update).',
      '',
      '- Patch `openssl`',
      '- Re-scan image via [docs](https://tidecheck.io/docs) or [bad](javascript:alert(1))',
      '',
      '| Package | Severity |',
      '| --- | --- |',
      '| openssl | CRITICAL |',
      '',
      '```bash',
      'trivy image nginx:latest',
      '```',
      '',
      '<script>alert("xss")</script>',
    ].join('\n')

    const wrapper = mount(AiMarkdown, {
      props: { content: markdown },
      global: { plugins: [i18n] },
    })

    expect(wrapper.get('h2').text()).toBe('Scan Summary')
    expect(wrapper.get('strong').text()).toBe('2 critical')
    expect(wrapper.get('em').text()).toBe('urgent')
    expect(wrapper.findAll('ul li')).toHaveLength(2)
    expect(wrapper.find('table').exists()).toBe(true)
    expect(wrapper.find('thead th').text()).toBe('Package')
    expect(wrapper.find('pre code').text()).toBe('trivy image nginx:latest')

    const links = wrapper.findAll('a')
    expect(links).toHaveLength(1)
    expect(links[0]!.attributes('href')).toBe('https://tidecheck.io/docs')
    expect(wrapper.html()).not.toContain('javascript:')
    expect(wrapper.find('script').exists()).toBe(false)
    expect(wrapper.text()).toContain('<script>alert("xss")</script>')

    const msgWrapper = mount(AiMessage, {
      props: {
        message: {
          id: 'msg-md-1',
          role: 'assistant',
          parts: [{ type: 'text', text: '**Severity:** `HIGH`' }],
        },
      },
      global: { plugins: [i18n] },
    })
    expect(msgWrapper.get('[data-slot="ai-markdown"] strong').text()).toBe('Severity:')
    expect(msgWrapper.get('[data-slot="ai-markdown"] code').text()).toBe('HIGH')
  })

  it('calls /api/mcp SSE stream for triggerImageScan and delivers findings summary without stopping on QUEUED', async () => {
    const i18n = createTestI18n('en')
    const router = makeRouter()
    await router.push('/ai-chat')
    await router.isReady()

    mockedApiFetch.mockImplementation(async (path: string) => {
      if (path === '/settings') return configuredAiSettings
      if (path === '/images') return sampleImages
      if (path === '/schedules') return sampleSchedules
      return []
    })

    const mcpSseBody =
      'event: message\n'
      + 'data: {"jsonrpc":"2.0","method":"notifications/progress","params":{"progressToken":"tok-1","progress":1,"total":120,"message":"Scan progress: 0/1 finished","data":{"phase":"polling","jobs":[{"id":5,"imageId":1,"imageReference":"alpine:3.20","scheduleId":null,"status":"RUNNING","scanners":["trivy","grype"],"triggeredBy":"admin","errorMessage":null,"createdAt":"2026-11-22T20:00:00Z","startedAt":"2026-11-22T20:00:01Z","finishedAt":null}],"logs":[{"jobId":5,"status":"RUNNING","offset":0,"content":"Running scanner: trivy","finished":false}]}}}\n\n'
      + 'event: message\n'
      + 'data: {"jsonrpc":"2.0","id":"tc-mcp-1","result":{"content":[{"type":"text","text":"{}"}],"structuredContent":{"completed":true,"timedOut":false,"jobs":[{"id":5,"imageId":1,"imageReference":"alpine:3.20","scheduleId":null,"status":"COMPLETED","scanners":["trivy","grype"],"triggeredBy":"admin","errorMessage":null,"createdAt":"2026-11-22T20:00:00Z","startedAt":"2026-11-22T20:00:01Z","finishedAt":"2026-11-22T20:00:08Z"}],"logs":[{"jobId":5,"status":"COMPLETED","offset":42,"content":"[trivy] found 1 CRITICAL CVE-2026-0001","finished":true}],"findingsSummary":{"total":1,"bySeverity":{"CRITICAL":1},"topFindings":[{"id":90,"scanJobId":5,"scanner":"trivy","vulnId":"CVE-2026-0001","severity":"CRITICAL","component":"openssl","version":"3.0.1","detail":"OpenSSL bug","status":"OPEN","createdAt":"2026-11-22T20:00:08Z"}]}},"isError":false}}\n\n'

    const fetchSpy = vi.fn().mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = input instanceof Request ? input.url : String(input)
      if (url.endsWith('/api/mcp')) {
        const bodyText = input instanceof Request
          ? await input.clone().text()
          : String(init?.body ?? '')
        const rpc = bodyText
          ? (JSON.parse(bodyText) as {
              id?: string | number
              method?: string
              params?: { name?: string }
            })
          : {}
        if (rpc.method === 'initialize') {
          return new Response(
            JSON.stringify({
              jsonrpc: '2.0',
              id: rpc.id,
              result: {
                protocolVersion: '2025-03-26',
                capabilities: { tools: {} },
                serverInfo: { name: 'mock-mcp', version: '1' },
              },
            }),
            {
              status: 200,
              headers: { 'Content-Type': 'application/json', 'Mcp-Session-Id': 'test-session' },
            },
          )
        }
        if (rpc.method === 'notifications/initialized') {
          return new Response(null, { status: 202 })
        }
        if (rpc.method === 'tools/call' && rpc.params?.name === 'inspect_scan_logs') {
          return new Response(
            JSON.stringify({
              jsonrpc: '2.0',
              id: rpc.id,
              result: {
                structuredContent: {
                  jobId: '5',
                  imageId: '1',
                  imageReference: 'alpine:3.20',
                  scanners: ['trivy', 'grype'],
                  status: 'COMPLETED',
                  offset: 42,
                  content: '[trivy] found 1 CRITICAL CVE-2026-0001',
                  finished: true,
                },
                isError: false,
              },
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } },
          )
        }
        const body = mcpSseBody.replace('"id":"tc-mcp-1"', `"id":${JSON.stringify(rpc.id)}`)
        return new Response(body, {
          status: 200,
          headers: { 'Content-Type': 'text/event-stream' },
        })
      }
      return new Response('{}', { status: 404 })
    })
    vi.stubGlobal('fetch', fetchSpy)

    const aiChat = useAiChatStore()
    const imagesStore = useImagesStore()
    const schedulesStore = useSchedulesStore()
    aiChat.setLanguageModelOverride(
      createLocalTidecheckModel({
        getImages: () => imagesStore.items,
        getSchedules: () => schedulesStore.items,
        getAttachedImageIds: () => aiChat.attachedImages.map((item) => item.id),
      }),
    )

    const wrapper = mount(AiChatView, {
      global: { plugins: [i18n, router] },
    })
    await flushPromises()

    const textarea = wrapper.get('#ai-chat-prompt-textarea')
    await textarea.setValue('Scan alpine:3.20 with trivy and grype')
    await wrapper.get('[data-slot="ai-prompt-input"]').trigger('submit')

    await vi.waitFor(() => {
      expect(
        fetchSpy.mock.calls.some(([input]) => {
          const url = input instanceof Request ? input.url : String(input)
          return url.includes('/api/mcp')
        }),
      ).toBe(true)
      expect(wrapper.text()).toContain('Scan #5')
      expect(wrapper.text()).toContain('COMPLETED')
      expect(wrapper.text()).toContain('[trivy] found 1 CRITICAL CVE-2026-0001')
    })
  })
})
